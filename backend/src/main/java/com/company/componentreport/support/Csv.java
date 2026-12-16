package com.company.componentreport.support;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Writes rows as a CSV download that opens cleanly in Excel and Google Sheets. */
public final class Csv {

    private Csv() {}

    /** A CSV column: the header label and the row key it reads. */
    public record Column(String label, String key) {}

    public static Column col(String label, String key) {
        return new Column(label, key);
    }

    public static ResponseEntity<byte[]> download(String name, List<Column> columns, List<Map<String, Object>> rows) {
        StringBuilder out = new StringBuilder("﻿"); // byte order mark so Excel reads UTF-8
        out.append(String.join(",", columns.stream().map(c -> escape(c.label())).toList())).append("\r\n");
        for (Map<String, Object> row : rows) {
            out.append(String.join(",", columns.stream()
                    .map(c -> escape(format(Rows.instant(row.get(c.key())))))
                    .toList())).append("\r\n");
        }
        String filename = name + "-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String format(Object value) {
        return value == null ? "" : value.toString();
    }

    static String escape(String value) {
        String v = value;
        // Stop spreadsheet apps from running cell text as a formula.
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
