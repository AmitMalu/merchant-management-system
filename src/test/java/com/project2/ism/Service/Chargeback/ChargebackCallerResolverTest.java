package com.project2.ism.Service.Chargeback;

import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Who may handle a chargeback case and who may approve its money: checked on the server, from the login. */
class ChargebackCallerResolverTest {

    private UserRepository users;
    private EmployeeProfileRepository profiles;
    private ChargebackCallerResolver resolver;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        profiles = mock(EmployeeProfileRepository.class);
        resolver = new ChargebackCallerResolver(users, profiles);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void login(String email, String role, String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email, null, Set.of(new SimpleGrantedAuthority("ROLE_" + role))));
        User u = new User();
        u.setId(10);
        u.setEmail(email);
        u.setRole(role);
        Set<Permission> perms = new java.util.HashSet<>();
        for (String p : permissions) {
            Permission permission = new Permission();
            permission.setName(p);
            perms.add(permission);
        }
        u.setPermissions(perms);
        when(users.findByEmail(email)).thenReturn(Optional.of(u));
    }

    private void asEmployee() {
        EmployeeProfile p = new EmployeeProfile();
        p.setFullName("Employee One");
        when(profiles.findByUserId(10L)).thenReturn(Optional.of(p));
    }

    private static HttpStatus statusOf(Runnable r) {
        return assertThrows(ChargebackApiException.class, r::run).getStatus();
    }

    @Test
    void noLogin_isUnauthorized() {
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(resolver::requireHandler));
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(resolver::requireApprover));
    }

    @Test
    void aMerchantOrAnyOtherRole_isForbidden() {
        login("m@example.com", "MERCHANT", "Chargeback Management");
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireHandler));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireApprover));
    }

    @Test
    void theSuperAdmin_mayDoEverything() {
        login("sa@example.com", "SUPER_ADMIN");
        assertTrue(resolver.requireHandler().superAdmin());
        assertTrue(resolver.requireApprover().superAdmin());
        assertTrue(resolver.canApprove());
    }

    @Test
    void anAdminWithoutThePermission_isForbidden() {
        login("a@example.com", "ADMIN", "Reports");
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireHandler));
        assertFalse(resolver.canApprove());
    }

    @Test
    void anAdminWithManagement_canHandle_butNotApprove() {
        login("a@example.com", "ADMIN", "Chargeback Management");
        assertEquals("a@example.com", resolver.requireHandler().email());
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireApprover));
        assertFalse(resolver.canApprove());
    }

    @Test
    void anAdminWithResolve_canApprove() {
        login("a@example.com", "ADMIN", "Chargeback Resolve");
        assertDoesNotThrow(resolver::requireApprover);
        assertTrue(resolver.canApprove());
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireHandler), "the two permissions are separate");
    }

    @Test
    void anEmployeeWithManagement_canHandle_andIsKnownByName() {
        login("e@example.com", "ADMIN", "Chargeback Management");
        asEmployee();
        ChargebackCallerResolver.Caller caller = resolver.requireHandler();
        assertEquals("Employee One", caller.name());
        assertTrue(caller.employee());
    }

    @Test
    void anEmployee_canNeverApproveMoney_evenWithThePermission() {
        login("e@example.com", "ADMIN", "Chargeback Management", "Chargeback Resolve");
        asEmployee();
        assertEquals(HttpStatus.FORBIDDEN, statusOf(resolver::requireApprover));
        assertFalse(resolver.canApprove());
    }

    @Test
    void thePermissionNameIsMatchedIgnoringCaseAndSpaces() {
        login("a@example.com", "ADMIN", "  chargeback management ");
        assertDoesNotThrow(resolver::requireHandler);
    }

    @Test
    void aLoginForAnUnknownUser_isUnauthorized() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "ghost@example.com", null, Set.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        when(users.findByEmail("ghost@example.com")).thenReturn(Optional.empty());
        assertEquals(HttpStatus.UNAUTHORIZED, statusOf(resolver::requireHandler));
    }
}
