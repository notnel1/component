package com.company.componentreport.aem;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UsageCalculatorTest {

    private static ComponentInstance at(String path, String key) {
        return new ComponentInstance(path, key);
    }

    @Test
    void countsEveryInstanceIncludingRepeatsOnOnePage() {
        var usage = UsageCalculator.calculate(List.of(
                at("/p/jcr:content/root/a", "headline-text"),
                at("/p/jcr:content/root/b", "headline-text"),
                at("/p/jcr:content/root/c", "button")), Set.of("headline-text", "button"));

        assertThat(usage.instancesByComponent()).isEqualTo(Map.of("headline-text", 2, "button", 1));
        assertThat(usage.nesting()).isEmpty();
    }

    @Test
    void recordsTheWholeChainOfParents() {
        // A contains B, B contains C
        var usage = UsageCalculator.calculate(List.of(
                at("/p/jcr:content/root/a", "comp-a"),
                at("/p/jcr:content/root/a/items/b", "comp-b"),
                at("/p/jcr:content/root/a/items/b/inner/c", "comp-c")), Set.of("comp-a", "comp-b", "comp-c"));

        assertThat(usage.nesting()).containsEntry(new UsageCalculator.Nesting("comp-a", "comp-b", "comp-a"), 1)
                .containsEntry(new UsageCalculator.Nesting("comp-b", "comp-c", "comp-a>comp-b"), 1)
                .hasSize(2);
    }

    @Test
    void siblingsWithSimilarNamesAreNotNested() {
        // "/root/b-c" sorts between "/root/b" and "/root/b/x" as plain text; it must not break the chain.
        var usage = UsageCalculator.calculate(List.of(
                at("/p/jcr:content/root/b", "card"),
                at("/p/jcr:content/root/b-c", "button"),
                at("/p/jcr:content/root/b/x", "icon")), Set.of("card", "button", "icon"));

        assertThat(usage.nesting()).containsOnlyKeys(new UsageCalculator.Nesting("card", "icon", "card"));
    }

    @Test
    void unknownIdsAreReportedNotCounted() {
        var usage = UsageCalculator.calculate(List.of(
                at("/p/jcr:content/root/a", "legacy-thing"),
                at("/p/jcr:content/root/a/b", "button")), Set.of("button"));

        assertThat(usage.instancesByComponent()).isEqualTo(Map.of("button", 1));
        assertThat(usage.unmatched()).isEqualTo(Map.of("legacy-thing", 1));
        assertThat(usage.nesting()).isEmpty(); // an unknown component can't be a parent row
    }
}
