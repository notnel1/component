package com.company.componentreport.github;

import static org.assertj.core.api.Assertions.assertThat;

import com.company.componentreport.config.AppProperties;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WebhookSignatureTest {

    @Test
    void acceptsOnlyTheRightSignature() throws Exception {
        var props = new AppProperties(new AppProperties.Security(true, true), null,
                new AppProperties.GitHub("https://api.github.com", "", "s3cret", List.of(), List.of(), List.of()), null);
        var controller = new GitHubWebhookController(props, null, null);
        byte[] body = "{\"ref\":\"refs/heads/main\"}".getBytes(StandardCharsets.UTF_8);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("s3cret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String good = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));

        assertThat(controller.validSignature(body, good)).isTrue();
        assertThat(controller.validSignature(body, "sha256=00")).isFalse();
        assertThat(controller.validSignature(body, null)).isFalse();
    }

    @Test
    void scansOnlyOnDefaultBranchPushes() {
        var json = JsonMapper.builder().build();
        assertThat(GitHubWebhookController.isDefaultBranchPush(json.readTree(
                "{\"ref\":\"refs/heads/main\",\"repository\":{\"default_branch\":\"main\"}}"))).isTrue();
        assertThat(GitHubWebhookController.isDefaultBranchPush(json.readTree(
                "{\"ref\":\"refs/heads/feature/x\",\"repository\":{\"default_branch\":\"main\"}}"))).isFalse();
    }
}
