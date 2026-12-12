package org.mcfb.rescueroute.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.*;

/** Minimal RFC-4180 CSV reader (quoted fields, embedded commas/quotes). Values are kept as trimmed strings. */
public final class CsvTable {
    private final String name;
    private final List<String> header;
    private final List<Map<String, String>> rows;

    private CsvTable(String name, List<String> header, List<Map<String, String>> rows) {
        this.name = name;
        this.header = header;
        this.rows = rows;
    }

    public static CsvTable parse(String name, Reader reader) throws IOException {
        List<List<String>> records = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(reader)) {
            StringBuilder field = new StringBuilder();
            List<String> rec = new ArrayList<>();
            boolean inQuotes = false;
            int c;
            boolean any = false;
            while ((c = br.read()) != -1) {
                any = true;
                char ch = (char) c;
                if (inQuotes) {
                    if (ch == '"') {
                        br.mark(1);
                        int n = br.read();
                        if (n == '"') field.append('"');
                        else { inQuotes = false; if (n != -1) br.reset(); }
                    } else field.append(ch);
                } else if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    rec.add(field.toString()); field.setLength(0);
                } else if (ch == '\n' || ch == '\r') {
                    if (ch == '\r') { br.mark(1); int n = br.read(); if (n != '\n' && n != -1) br.reset(); }
                    rec.add(field.toString()); field.setLength(0);
                    records.add(rec); rec = new ArrayList<>();
                } else field.append(ch);
            }
            if (any && (field.length() > 0 || !rec.isEmpty())) { rec.add(field.toString()); records.add(rec); }
        }
        records.removeIf(r -> r.size() == 1 && r.get(0).isBlank());
        if (records.isEmpty()) throw new DataLoadException(name + ": file is empty (no header row).");
        List<String> header = new ArrayList<>();
        for (String h : records.get(0)) header.add(h.trim().replace("﻿", ""));
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 1; i < records.size(); i++) {
            List<String> r = records.get(i);
            Map<String, String> m = new LinkedHashMap<>();
            for (int j = 0; j < header.size(); j++) m.put(header.get(j), j < r.size() ? r.get(j).trim() : "");
            rows.add(m);
        }
        return new CsvTable(name, header, rows);
    }

    /** Throws an understandable error listing every required column that is missing. */
    public void requireColumns(String... cols) {
        List<String> missing = new ArrayList<>();
        for (String c : cols) if (!header.contains(c)) missing.add(c);
        if (!missing.isEmpty())
            throw new DataLoadException(name + " is missing required column(s): " + String.join(", ", missing)
                    + ". Found columns: " + String.join(", ", header));
    }

    public List<String> header() { return header; }
    public List<Map<String, String>> rows() { return rows; }
    public String name() { return name; }
}
