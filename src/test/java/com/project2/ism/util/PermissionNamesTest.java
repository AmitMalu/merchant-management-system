package com.project2.ism.util;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PermissionNamesTest {

    @Test
    void parseIgnoresBlanksAndDuplicatesAndKeepsOrder() {
        assertEquals(List.of("Vendor List", "Reports"), List.copyOf(PermissionNames.parse(" Vendor List| Reports ||Vendor List")));
        assertTrue(PermissionNames.parse((String) null).isEmpty());
        assertTrue(PermissionNames.parse("  ").isEmpty());
        assertEquals(List.of("A", "B"), List.copyOf(PermissionNames.parse(List.of(" A", "B ", "", "A"))));
    }

    @Test
    void joinSortsAndRemovesDuplicates() {
        assertEquals("Customer List|Reports|Vendor List", PermissionNames.join(List.of("Vendor List", "Customer List", "Reports", "Reports")));
    }

    @Test
    void effectiveIsPresetMinusRemovedPlusExtra() {
        Set<String> result = PermissionNames.effective(List.of("A", "B", "C"), List.of("D"), List.of("B"));
        assertEquals(Set.of("A", "C", "D"), result);
    }

    @Test
    void aNameWithACommaSurvivesTheRoundTrip() {
        // the separator is "|", so commas in a permission name are fine
        assertEquals(Set.of("Reports, daily"), PermissionNames.parse(PermissionNames.join(List.of("Reports, daily"))));
    }
}
