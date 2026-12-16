package com.company.componentreport.aem;

import com.company.componentreport.config.AppProperties;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to the AEM as a Cloud Service author instance with an OAuth server-to-server
 * technical account (see "Getting AEM API access" in the build plan). Read-only.
 */
@Component
public class AemClient {

    private static final Logger log = LoggerFactory.getLogger(AemClient.class);

    private final AppProperties.Aem config;
    private final JsonMapper json;
    private final HttpClient http;

    private String cachedToken;
    private Instant tokenExpiresAt = Instant.EPOCH;

    public AemClient(AppProperties properties, JsonMapper json) {
        this.config = properties.aem();
        this.json = json;
        this.http = HttpClient.newBuilder()
                .proxy(ProxySelector.getDefault())
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public String environment() {
        return config.environment();
    }

    /** Lists every cq:Page under the configured root paths. Templates: only their "structure" page. */
    public List<String> listPages() throws IOException, InterruptedException {
        List<String> paths = new ArrayList<>();
        for (String root : config.rootPaths()) {
            int offset = 0;
            while (true) {
                Map<String, String> query = new LinkedHashMap<>();
                query.put("path", root);
                query.put("type", "cq:Page");
                query.put("orderby", "path");
                query.put("p.limit", String.valueOf(config.queryPageSize()));
                query.put("p.offset", String.valueOf(offset));
                query.put("p.hits", "selective");
                query.put("p.properties", "jcr:path");
                JsonNode result = getJson("/bin/querybuilder.json?" + encode(query));
                JsonNode hits = result.path("hits");
                for (JsonNode hit : hits) {
                    String path = hit.path("jcr:path").asString();
                    if (path.startsWith("/conf/") && !path.endsWith("/structure")) {
                        continue; // a template's "initial" content is copied into new pages; count "structure" only
                    }
                    paths.add(path);
                }
                if (hits.size() < config.queryPageSize()) {
                    break;
                }
                offset += hits.size();
            }
        }
        return paths;
    }

    /** Reads one page's content tree and returns its components. */
    public PageContent readPage(String pagePath) throws IOException, InterruptedException {
        String url = pagePath + "/jcr:content.infinity.json";
        HttpResponse<String> response = send(url);
        if (response.statusCode() == 300) {
            // AEM refuses very large trees with "300 Multiple Choices". Ask QueryBuilder for the component nodes instead.
            log.info("Page {} is too large for infinity.json, using QueryBuilder", pagePath);
            return readLargePage(pagePath);
        }
        if (response.statusCode() == 404) {
            return null; // page was deleted while the scan ran
        }
        ensureOk(response, url);
        JsonNode content = json.readTree(response.body());
        return PageContentParser.parse(pagePath, content, config.componentIdProperty());
    }

    private PageContent readLargePage(String pagePath) throws IOException, InterruptedException {
        JsonNode pageProps = getJson(pagePath + "/jcr:content.json");
        List<ComponentInstance> instances = new ArrayList<>();
        int offset = 0;
        while (true) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("path", pagePath + "/jcr:content");
            query.put("property", config.componentIdProperty());
            query.put("property.operation", "exists");
            query.put("p.limit", String.valueOf(config.queryPageSize()));
            query.put("p.offset", String.valueOf(offset));
            query.put("p.hits", "selective");
            query.put("p.properties", "jcr:path " + config.componentIdProperty());
            JsonNode hits = getJson("/bin/querybuilder.json?" + encode(query)).path("hits");
            for (JsonNode hit : hits) {
                instances.add(new ComponentInstance(
                        hit.path("jcr:path").asString(),
                        hit.path(config.componentIdProperty()).asString().trim()));
            }
            if (hits.size() < config.queryPageSize()) {
                break;
            }
            offset += hits.size();
        }
        return PageContentParser.fromQueryHits(pagePath, pageProps, instances);
    }

    private JsonNode getJson(String pathAndQuery) throws IOException, InterruptedException {
        HttpResponse<String> response = send(pathAndQuery);
        ensureOk(response, pathAndQuery);
        return json.readTree(response.body());
    }

    private HttpResponse<String> send(String pathAndQuery) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.authorUrl() + encodePath(pathAndQuery)))
                .header("Authorization", "Bearer " + token())
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(60))
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void ensureOk(HttpResponse<String> response, String what) throws IOException {
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            synchronized (this) {
                tokenExpiresAt = Instant.EPOCH; // force a fresh token next time
            }
            throw new IOException("AEM refused access (" + response.statusCode() + ") to " + what
                    + ". Check the technical account's permissions.");
        }
        if (response.statusCode() / 100 != 2) {
            throw new IOException("AEM returned " + response.statusCode() + " for " + what);
        }
    }

    /** Exchanges the technical account's client credentials for a bearer token, cached until it expires. */
    synchronized String token() throws IOException, InterruptedException {
        if (config.staticToken() != null && !config.staticToken().isBlank()) {
            return config.staticToken();
        }
        if (cachedToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedToken;
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "client_credentials");
        form.put("client_id", config.clientId());
        form.put("client_secret", config.clientSecret());
        form.put("scope", config.scopes());
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.imsTokenUrl()))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(encode(form)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Adobe IMS token request failed with " + response.statusCode()
                    + ". Check AEM_CLIENT_ID, AEM_CLIENT_SECRET and AEM_SCOPES.");
        }
        JsonNode body = json.readTree(response.body());
        cachedToken = body.path("access_token").asString();
        long expiresIn = body.path("expires_in").asLong(3600);
        tokenExpiresAt = Instant.now().plusSeconds(Math.max(60, expiresIn - 120));
        return cachedToken;
    }

    private static String encode(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /** Encodes characters that are legal in JCR names but not in URLs (spaces, colons stay as-is). */
    private static String encodePath(String pathAndQuery) {
        int q = pathAndQuery.indexOf('?');
        String path = q >= 0 ? pathAndQuery.substring(0, q) : pathAndQuery;
        String query = q >= 0 ? pathAndQuery.substring(q) : "";
        return path.replace(" ", "%20") + query;
    }
}
