package com.company.componentreport.github;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ComponentExtractorTest {

    @Test
    void readsIdTypeAndFormatFromAComponentFolder() {
        var files = List.of(
                new ComponentExtractor.SourceFile("src/components/HeadlineText/HeadlineText.tsx", """
                        export const HeadlineText = () => <h1/>;
                        HeadlineText.componentId = 'headline-text';
                        HeadlineText.componentFormat = "Omni-Channel";
                        """),
                new ComponentExtractor.SourceFile("src/components/HeadlineText/meta.json", """
                        { "componentType": "atom" }
                        """),
                new ComponentExtractor.SourceFile("src/utils/format.ts", "export const x = 1;"));

        var components = ComponentExtractor.extract("org/design-system", files);

        assertThat(components).hasSize(1);
        var c = components.getFirst();
        assertThat(c.componentKey()).isEqualTo("headline-text");
        assertThat(c.name()).isEqualTo("Headline Text");
        assertThat(c.componentType()).isEqualTo("Atom");
        assertThat(c.componentFormat()).isEqualTo("Omni-Channel");
        assertThat(c.folder()).isEqualTo("src/components/HeadlineText");
    }

    @Test
    void usesComponentNameWhenGivenAndFolderNameForIndexFiles() {
        var files = List.of(
                new ComponentExtractor.SourceFile("src/button/index.tsx", "static componentId = \"button\";"),
                new ComponentExtractor.SourceFile("src/card/index.tsx",
                        "componentId: 'card', componentName: 'Product Card', componentType: 'Molecule'"));

        var components = ComponentExtractor.extract("org/ds", files);

        assertThat(components).extracting(ComponentDeclaration::name).containsExactly("Button", "Product Card");
    }
}
