package com.company.componentreport.aem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Counts instances per component on one page and works out which components sit inside which.
 * Nesting comes from the JCR paths: a component node whose path starts with another component
 * node's path is inside it.
 */
public final class UsageCalculator {

    private UsageCalculator() {}

    public record Nesting(String parentKey, String childKey, String ancestorPath) {}

    public record PageUsage(
            Map<String, Integer> instancesByComponent,
            Map<Nesting, Integer> nesting,
            Map<String, Integer> unmatched) {}

    public static PageUsage calculate(List<ComponentInstance> instances, Set<String> knownKeys) {
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Integer> unmatched = new HashMap<>();
        Map<Nesting, Integer> nesting = new HashMap<>();

        List<ComponentInstance> sorted = new ArrayList<>(instances);
        // '/' sorts before every other character so a node's children come right after it.
        sorted.sort(Comparator.comparing(i -> i.path().replace('/', '\u0000')));

        // Stack of known component instances that contain the current node.
        List<ComponentInstance> stack = new ArrayList<>();
        for (ComponentInstance instance : sorted) {
            while (!stack.isEmpty() && !isInside(instance.path(), stack.getLast().path())) {
                stack.removeLast();
            }
            if (!knownKeys.contains(instance.componentKey())) {
                unmatched.merge(instance.componentKey(), 1, Integer::sum);
                continue;
            }
            counts.merge(instance.componentKey(), 1, Integer::sum);
            if (!stack.isEmpty()) {
                String ancestorPath = String.join(">", stack.stream().map(ComponentInstance::componentKey).toList());
                Nesting key = new Nesting(stack.getLast().componentKey(), instance.componentKey(), ancestorPath);
                nesting.merge(key, 1, Integer::sum);
            }
            stack.add(instance);
        }
        return new PageUsage(counts, nesting, unmatched);
    }

    private static boolean isInside(String path, String ancestorPath) {
        return path.startsWith(ancestorPath + "/");
    }
}
