package com.example.systempractice;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** What a staff account may do. Managers and admins have all of these; tenants have none. */
public enum Permission {
    ROOMS("Manage rooms"),
    TENANTS("Assign tenants to rooms"),
    PAYMENTS("Record payments"),
    REQUESTS("Handle maintenance requests"),
    HISTORY("View history");

    private final String label;
    Permission(String label) { this.label = label; }
    public String label() { return label; }

    /** Reads the comma-separated list stored on the account. Unknown names are ignored. */
    static Set<Permission> parse(String csv) {
        Set<Permission> result = EnumSet.noneOf(Permission.class);
        if (csv == null) return result;
        for (String part : csv.split(",")) {
            String name = part.trim().toUpperCase(Locale.ROOT);
            if (name.isEmpty()) continue;
            try { result.add(valueOf(name)); } catch (IllegalArgumentException ignored) { }
        }
        return result;
    }

    static String toCsv(Set<Permission> permissions) {
        StringBuilder sb = new StringBuilder();
        for (Permission p : Permission.values()) {
            if (permissions.contains(p)) { if (sb.length() > 0) sb.append(','); sb.append(p.name()); }
        }
        return sb.toString();
    }
}
