package com.company.componentreport.github;

import com.company.componentreport.config.AppProperties;
import com.company.componentreport.scan.ScanService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Receives GitHub's push webhook. No SSO here: the request is trusted only if its signature matches. */
@RestController
public class GitHubWebhookController {

    private final AppProperties.GitHub config;
    private final ScanService scans;
    private final JsonMapper json;

    public GitHubWebhookController(AppProperties properties, ScanService scans, JsonMapper json) {
        this.config = properties.github();
        this.scans = scans;
        this.json = json;
    }

    @PostMapping("/api/webhooks/github")
    public ResponseEntity<Map<String, String>> receive(
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody byte[] body) throws Exception {
        if (!validSignature(body, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Bad signature"));
        }
        if ("ping".equals(event)) {
            return ResponseEntity.ok(Map.of("status", "pong"));
        }
        if (!"push".equals(event)) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }
        if (!isDefaultBranchPush(json.readTree(body))) {
            return ResponseEntity.ok(Map.of("status", "ignored: not the default branch"));
        }
        scans.requestPushScan();
        return ResponseEntity.accepted().body(Map.of("status", "scan queued"));
    }

    /** Only pushes to a repo's default branch change what the app reports. */
    static boolean isDefaultBranchPush(JsonNode payload) {
        String ref = payload.path("ref").asString("");
        String defaultBranch = payload.path("repository").path("default_branch").asString("");
        return defaultBranch.isEmpty() || ref.equals("refs/heads/" + defaultBranch);
    }

    boolean validSignature(byte[] body, String signature) throws Exception {
        if (config.webhookSecret() == null || config.webhookSecret().isBlank() || signature == null
                || !signature.startsWith("sha256=")) {
            return false;
        }
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(config.webhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] expected = mac.doFinal(body);
        byte[] given;
        try {
            given = HexFormat.of().parseHex(signature.substring("sha256=".length()));
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(expected, given);
    }
}
