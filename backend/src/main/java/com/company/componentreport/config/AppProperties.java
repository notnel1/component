package com.company.componentreport.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Everything the app needs to know about the outside world. Set these through
 * environment variables (see application.yml and the README), never in code.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Security security, Aem aem, GitHub github, Scan scan) {

    /**
     * enabled=false turns off SSO for local development only (everyone is "local-dev").
     * enableLogin=false (with SSO on) lets people view the app without signing in; making
     * changes (starting scans, editing product teams) still asks them to sign in.
     */
    public record Security(boolean enabled, @DefaultValue("true") boolean enableLogin) {}

    public record Aem(
            /** Environment label stored with every page, e.g. "prod". */
            String environment,
            /** Author instance URL, e.g. https://author-p12345-e67890.adobeaemcloud.com */
            String authorUrl,
            /** Adobe IMS token endpoint. */
            String imsTokenUrl,
            String clientId,
            String clientSecret,
            /** Comma-separated scopes from the AEM Developer Console technical account. */
            String scopes,
            /** Optional fixed bearer token (local testing only). Overrides the IMS exchange. */
            String staticToken,
            /** Where pages, fragments and templates live. */
            List<String> rootPaths,
            /** Name of the JCR property that holds the component id. */
            String componentIdProperty,
            /** How many page requests run at the same time. */
            int parallelRequests,
            int queryPageSize) {}

    public record GitHub(
            /** https://api.github.com or https://github.example.com/api/v3 for GitHub Enterprise. */
            String apiUrl,
            String token,
            String webhookSecret,
            /** Repositories to read, "owner/name". */
            List<String> repositories,
            /** Only files under these folders are read (empty = whole repo). */
            List<String> includePaths,
            /** File extensions that can declare a component. */
            List<String> fileExtensions) {}

    public record Scan(
            /** Spring cron expression for the nightly run, e.g. "0 0 2 * * *". */
            String nightlyCron,
            String timeZone,
            boolean nightlyEnabled,
            /** Pushes within this many seconds are merged into one run. */
            int pushDebounceSeconds) {}
}
