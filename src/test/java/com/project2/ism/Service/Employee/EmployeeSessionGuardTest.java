package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Users.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmployeeSessionGuardTest {

    private ShiftPolicyService policy;
    private EmployeeSessionGuard guard;

    @BeforeEach
    void setUp() {
        policy = mock(ShiftPolicyService.class);
        guard = new EmployeeSessionGuard(policy, 60);
    }

    private static User user(int id, String role) {
        User u = new User();
        u.setId(id);
        u.setEmail("u" + id + "@x.in");
        u.setRole(role);
        return u;
    }

    private static ShiftPolicyService.Access allowed(Long endMillis) {
        return new ShiftPolicyService.Access(true, null, endMillis);
    }

    private static ShiftPolicyService.Access denied(String message) {
        return new ShiftPolicyService.Access(false, message, null);
    }

    @Test
    void onlyAdminRoleUsersAreEverLookedUp() {
        assertNull(guard.denialReason(user(1, "MERCHANT")));
        assertNull(guard.denialReason(user(2, "FRANCHISE")));
        assertNull(guard.denialReason(user(3, "SUPER_ADMIN")));
        assertNull(guard.denialReason(null));
        verifyNoInteractions(policy);
    }

    @Test
    void anAdminTeamMemberWithoutAnEmployeeProfileIsLeftAlone() {
        User u = user(10, "ADMIN");
        when(policy.checkUser(u)).thenReturn(Optional.empty());
        assertNull(guard.denialReason(u));
    }

    @Test
    void aRefusedEmployeeGetsTheMessage() {
        User u = user(11, "ADMIN");
        when(policy.checkUser(u)).thenReturn(Optional.of(denied("Login is not allowed outside your shift (Morning 09:00-18:00).")));
        assertEquals("Login is not allowed outside your shift (Morning 09:00-18:00).", guard.denialReason(u));
    }

    @Test
    void theAnswerIsCached() {
        User u = user(12, "ADMIN");
        when(policy.checkUser(u)).thenReturn(Optional.of(allowed(null)));
        for (int i = 0; i < 5; i++) {
            assertNull(guard.denialReason(u));
        }
        verify(policy, times(1)).checkUser(u);
    }

    @Test
    void invalidateForcesANewLookup() {
        User u = user(13, "ADMIN");
        when(policy.checkUser(u)).thenReturn(Optional.of(allowed(null)));
        assertNull(guard.denialReason(u));

        when(policy.checkUser(u)).thenReturn(Optional.of(denied("Your employee account is inactive. Contact your admin.")));
        assertNull(guard.denialReason(u)); // still the cached "allowed"

        guard.invalidate(13);
        assertEquals("Your employee account is inactive. Contact your admin.", guard.denialReason(u));
    }

    @Test
    void aCachedAllowedAnswerIsCheckedAgainOnceTheShiftEndHasPassed() {
        User u = user(14, "ADMIN");
        when(policy.checkUser(u)).thenReturn(Optional.of(allowed(System.currentTimeMillis() - 1_000)));
        assertNull(guard.denialReason(u));

        when(policy.checkUser(u)).thenReturn(Optional.of(denied("Login is not allowed outside your shift (X).")));
        assertEquals("Login is not allowed outside your shift (X).", guard.denialReason(u));
    }

    @Test
    void aFailingLookupDoesNotLogEveryoneOut() {
        User u = user(15, "ADMIN");
        when(policy.checkUser(u)).thenThrow(new RuntimeException("database down"));
        assertNull(guard.denialReason(u));
    }
}
