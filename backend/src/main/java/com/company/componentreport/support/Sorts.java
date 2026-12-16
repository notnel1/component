package com.company.componentreport.support;

import java.util.Map;

/** Maps a sort name from the browser to a safe SQL expression (never pasted in as-is). */
public final class Sorts {

    private Sorts() {}

    public static String orderBy(String sort, String dir, Map<String, String> allowed, String fallback) {
        String column = allowed.getOrDefault(sort == null ? "" : sort, allowed.get(fallback));
        String direction = "asc".equalsIgnoreCase(dir) ? "asc" : "desc";
        return " order by " + column + " " + direction + " nulls last";
    }

    public static int size(Integer size) {
        if (size == null) {
            return 25;
        }
        return Math.max(1, Math.min(size, 200));
    }

    public static int page(Integer page) {
        return page == null || page < 0 ? 0 : page;
    }
}
