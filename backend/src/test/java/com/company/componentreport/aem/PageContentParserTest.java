package com.company.componentreport.aem;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PageContentParserTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void readsPageFactsAndComponents() {
        String content = """
                {
                  "jcr:primaryType": "cq:PageContent",
                  "jcr:title": "Login",
                  "cq:lastModified": "Tue Nov 10 2026 10:22:33 GMT+0000",
                  "cq:lastReplicationAction": "Activate",
                  "root": {
                    "jcr:primaryType": "nt:unstructured",
                    "hero": { "componentId": "headline-text", "text": "Hi" },
                    "form": { "componentId": "login-form",
                              "submit": { "componentId": "button" } }
                  }
                }""";
        PageContent page = PageContentParser.parse("/content/site/en-us/login", json.readTree(content), "componentId");

        assertThat(page.title()).isEqualTo("Login");
        assertThat(page.status()).isEqualTo("published");
        assertThat(page.language()).isEqualTo("en-us");
        assertThat(page.kind()).isEqualTo("page");
        assertThat(page.lastModified()).isNotNull();
        assertThat(page.instances()).extracting(ComponentInstance::componentKey)
                .containsExactlyInAnyOrder("headline-text", "login-form", "button");
        assertThat(page.instances()).extracting(ComponentInstance::path)
                .contains("/content/site/en-us/login/jcr:content/root/form/submit");
    }

    @Test
    void knowsFragmentsTemplatesAndDrafts() {
        assertThat(PageContentParser.kindOf("/content/experience-fragments/site/footer/master")).isEqualTo("experience-fragment");
        assertThat(PageContentParser.kindOf("/conf/site/settings/wcm/templates/page/structure")).isEqualTo("template");
        assertThat(PageContentParser.statusOf(null)).isEqualTo("draft");
        assertThat(PageContentParser.statusOf("Deactivate")).isEqualTo("unpublished");
        assertThat(PageContentParser.parseDate("2026-11-10T10:22:33.000Z")).isNotNull();
    }
}
