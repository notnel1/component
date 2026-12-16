package com.company.componentreport.github;

import com.company.componentreport.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads component repositories through the GitHub REST API. Read-only. */
@Component
public class GitHubClient {

    private static final Pattern LAST_PAGE = Pattern.compile("[?&]page=(\\d+)>;\\s*rel=\"last\"");
    private static final long MAX_FILE_BYTES = 512 * 1024;

    private final AppProperties.GitHub config;
    private final JsonMapper json;
    private final HttpClient http;

    public GitHubClient(AppProperties properties, JsonMapper json) {
        this.config = properties.github();
        this.json = json;
        this.http = HttpClient.newBuilder()
                .proxy(ProxySelector.getDefault())
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record RepoInfo(String fullName, String url, String defaultBranch, String headSha) {}

    public RepoInfo repoInfo(String fullName) throws IOException, InterruptedException {
        JsonNode repo = getJson("/repos/" + fullName).body();
        String branch = repo.path("default_branch").asString("main");
        JsonNode head = getJson("/repos/" + fullName + "/commits/" + enc(branch)).body();
        return new RepoInfo(fullName, repo.path("html_url").asString(), branch, head.path("sha").asString());
    }

    /** Downloads the repository at the given commit as a zip and returns the files that may declare components. */
    public List<ComponentExtractor.SourceFile> readSourceFiles(String fullName, String sha)
            throws IOException, InterruptedException {
        Path zip = Files.createTempFile("repo-", ".zip");
        try {
            HttpResponse<Path> response = http.send(request("/repos/" + fullName + "/zipball/" + sha).build(),
                    HttpResponse.BodyHandlers.ofFile(zip));
            if (response.statusCode() != 200) {
                throw new IOException("GitHub returned " + response.statusCode() + " downloading " + fullName);
            }
            List<ComponentExtractor.SourceFile> files = new ArrayList<>();
            try (ZipFile zipFile = new ZipFile(zip.toFile())) {
                Enumeration<? extends ZipEntry> entries = zipFile.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || entry.getSize() > MAX_FILE_BYTES) {
                        continue;
                    }
                    // Entries look like "owner-repo-abc123/src/components/Button/index.tsx"
                    String path = entry.getName().substring(entry.getName().indexOf('/') + 1);
                    if (!isCandidate(path)) {
                        continue;
                    }
                    try (InputStream in = zipFile.getInputStream(entry)) {
                        files.add(new ComponentExtractor.SourceFile(path,
                                new String(in.readAllBytes(), StandardCharsets.UTF_8)));
                    }
                }
            }
            return files;
        } finally {
            Files.deleteIfExists(zip);
        }
    }

    /** Returns [created, lastUpdated] from the Git history of a folder. */
    public OffsetDateTime[] folderDates(String fullName, String folder) throws IOException, InterruptedException {
        String base = "/repos/" + fullName + "/commits?per_page=1&path=" + enc(folder);
        Response first = getJson(base);
        if (!first.body().isArray() || first.body().isEmpty()) {
            return new OffsetDateTime[] {null, null};
        }
        OffsetDateTime updated = commitDate(first.body().get(0));
        OffsetDateTime created = updated;
        String link = first.link();
        if (link != null) {
            Matcher m = LAST_PAGE.matcher(link);
            if (m.find()) {
                Response last = getJson(base + "&page=" + m.group(1));
                if (last.body().isArray() && !last.body().isEmpty()) {
                    created = commitDate(last.body().get(0));
                }
            }
        }
        return new OffsetDateTime[] {created, updated};
    }

    private boolean isCandidate(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.contains("node_modules/") || lower.contains("/dist/") || lower.startsWith("dist/")
                || lower.contains("/build/") || lower.startsWith("build/")
                || lower.matches(".*\\.(test|spec|stories)\\.[a-z]+$")) {
            return false;
        }
        boolean extensionOk = config.fileExtensions().stream().anyMatch(ext -> lower.endsWith("." + ext));
        boolean folderOk = config.includePaths() == null || config.includePaths().isEmpty()
                || config.includePaths().stream().anyMatch(p -> path.startsWith(p.endsWith("/") ? p : p + "/"));
        return extensionOk && folderOk;
    }

    private static OffsetDateTime commitDate(JsonNode commit) {
        String date = commit.path("commit").path("committer").path("date").asString(null);
        return date == null ? null : OffsetDateTime.parse(date);
    }

    private record Response(JsonNode body, String link) {}

    private Response getJson(String pathAndQuery) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(pathAndQuery).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            throw new IOException("GitHub refused access (" + response.statusCode() + ") to " + pathAndQuery
                    + ". Check GITHUB_TOKEN and that it can read this repository.");
        }
        if (response.statusCode() / 100 != 2) {
            throw new IOException("GitHub returned " + response.statusCode() + " for " + pathAndQuery);
        }
        return new Response(json.readTree(response.body()), response.headers().firstValue("link").orElse(null));
    }

    private HttpRequest.Builder request(String pathAndQuery) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(config.apiUrl() + pathAndQuery))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .timeout(Duration.ofMinutes(2))
                .GET();
        if (config.token() != null && !config.token().isBlank()) {
            builder.header("Authorization", "Bearer " + config.token());
        }
        return builder;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
