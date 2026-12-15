package com.project2.ism.util;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Admin permission NAMES (for example "Vendor List") stored as one string separated by "|". The names are the same
 * ones the admin sidebar checks, so a name must match a row of the permissions table exactly.
 */
public final class PermissionNames {

    public static final String SEPARATOR = "|";

    private PermissionNames() {
    }

    /** "A| B ||A" -> [A, B]; blank-safe, order of first appearance kept. */
    public static Set<String> parse(String joined) {
        Set<String> out = new LinkedHashSet<>();
        if (joined == null || joined.isBlank()) {
            return out;
        }
        for (String part : joined.split("\\|")) {
            String name = part.trim();
            if (!name.isEmpty()) {
                out.add(name);
            }
        }
        return out;
    }

    public static Set<String> parse(Collection<String> names) {
        Set<String> out = new LinkedHashSet<>();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.trim().isEmpty()) {
                    out.add(n.trim());
                }
            }
        }
        return out;
    }

    /** Sorted, no duplicates: the form that is stored. */
    public static String join(Collection<String> names) {
        return String.join(SEPARATOR, new TreeSet<>(names));
    }

    /** (preset - removed) + extra. */
    public static Set<String> effective(Collection<String> preset, Collection<String> extra, Collection<String> removed) {
        Set<String> result = new LinkedHashSet<>(preset);
        result.removeAll(removed);
        result.addAll(extra);
        return result;
    }
}
