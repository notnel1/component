package com.company.componentreport.github;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds component declarations in source files. A component is any folder with a file that
 * contains a componentId, written in any of these ways:
 *
 * <pre>
 *   componentId: 'headline-text'          (JS/TS object)
 *   static componentId = "headline-text"  (class field)
 *   export const componentId = 'headline-text'
 *   "componentId": "headline-text"        (JSON)
 * </pre>
 *
 * componentType, componentFormat, componentName and componentDescription are read the same way
 * from any file in that folder. Pure function, no network: easy to unit test.
 */
public final class ComponentExtractor {

    private ComponentExtractor() {}

    public record SourceFile(String path, String content) {}

    private static Pattern field(String name) {
        return Pattern.compile("[\"']?\\b" + name + "[\"']?\\s*[:=]\\s*[\"'`]([^\"'`\\r\\n]+)[\"'`]");
    }

    private static final Pattern ID = field("componentId");
    private static final Pattern TYPE = field("componentType");
    private static final Pattern FORMAT = field("componentFormat");
    private static final Pattern NAME = field("componentName");
    private static final Pattern DESCRIPTION = field("componentDescription");

    public static List<ComponentDeclaration> extract(String repository, List<SourceFile> files) {
        // Gather fields per folder, then build one declaration per componentId.
        Map<String, Map<String, String>> byFolder = new LinkedHashMap<>();
        Map<String, List<String>> idsByFolder = new LinkedHashMap<>();
        for (SourceFile file : files) {
            String folder = folderOf(file.path());
            Map<String, String> fields = byFolder.computeIfAbsent(folder, f -> new LinkedHashMap<>());
            Matcher ids = ID.matcher(file.content());
            while (ids.find()) {
                List<String> list = idsByFolder.computeIfAbsent(folder, f -> new ArrayList<>());
                String id = ids.group(1).trim();
                if (!list.contains(id)) {
                    list.add(id);
                }
                fields.putIfAbsent("fileName", baseName(file.path()));
            }
            putFirst(fields, "type", TYPE, file.content());
            putFirst(fields, "format", FORMAT, file.content());
            putFirst(fields, "name", NAME, file.content());
            putFirst(fields, "description", DESCRIPTION, file.content());
        }

        List<ComponentDeclaration> result = new ArrayList<>();
        idsByFolder.forEach((folder, ids) -> {
            Map<String, String> fields = byFolder.get(folder);
            for (String id : ids) {
                String name = fields.get("name");
                if (name == null) {
                    name = ids.size() == 1 ? displayName(folder, fields.get("fileName"), id) : id;
                }
                result.add(new ComponentDeclaration(id, name, fields.get("description"),
                        normalizeType(fields.get("type")), fields.get("format"),
                        repository, folder, null, null));
            }
        });
        return result;
    }

    private static void putFirst(Map<String, String> fields, String key, Pattern pattern, String content) {
        if (fields.containsKey(key)) {
            return;
        }
        Matcher m = pattern.matcher(content);
        if (m.find()) {
            fields.put(key, m.group(1).trim());
        }
    }

    /** "atom" -> "Atom" so filters don't show the same type twice. */
    static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String t = type.trim();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1).toLowerCase();
    }

    private static String displayName(String folder, String fileName, String id) {
        String candidate = fileName;
        if (candidate == null || candidate.equalsIgnoreCase("index") || candidate.equalsIgnoreCase("component")
                || candidate.equalsIgnoreCase("package")) {
            int slash = folder.lastIndexOf('/');
            candidate = slash >= 0 ? folder.substring(slash + 1) : folder;
        }
        if (candidate == null || candidate.isBlank()) {
            candidate = id;
        }
        // "headline-text" or "HeadlineText" -> "Headline Text"
        String spaced = candidate.replaceAll("[-_]+", " ").replaceAll("([a-z])([A-Z])", "$1 $2").trim();
        StringBuilder out = new StringBuilder();
        for (String word : spaced.split("\\s+")) {
            if (!word.isEmpty()) {
                out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1)).append(' ');
            }
        }
        return out.toString().trim();
    }

    private static String folderOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(0, slash) : "";
    }

    private static String baseName(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
