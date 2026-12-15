package com.project2.ism.Service.Employee;

import com.project2.ism.Exception.EmployeeApiException;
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

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EmployeeCallerResolverTest {

    private UserRepository users;
    private EmployeeProfileRepository profiles;
    private EmployeeCallerResolver resolver;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        profiles = mock(EmployeeProfileRepository.class);
        resolver = new EmployeeCallerResolver(users, profiles);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void loggedInAs(String email, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(email, null, List.of(new SimpleGrantedAuthority(role))));
    }

    private User admin(int id, String... permissionNames) {
        User u = new User();
        u.setId(id);
        u.setEmail("a" + id + "@x.in");
        u.setRole("ADMIN");
        for (String n : permissionNames) {
            u.getPermissions().add(new Permission(n, n));
        }
        when(users.findByEmail(u.getEmail())).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void theSuperAdminIsAlwaysAllowed() {
        loggedInAs("boss@x.in", "ROLE_SUPER_ADMIN");
        EmployeeCallerResolver.Caller caller = resolver.requireManager();
        assertTrue(caller.superAdmin());
        assertEquals("boss@x.in", caller.email());
        assertTrue(resolver.requireSuperAdmin().superAdmin());
    }

    @Test
    void anAdminNeedsTheEmployeeManagementPermission() {
        User withPermission = admin(1, "Employee Management", "Reports");
        loggedInAs(withPermission.getEmail(), "ROLE_ADMIN");
        assertFalse(resolver.requireManager().superAdmin());

        User without = admin(2, "Reports");
        loggedInAs(without.getEmail(), "ROLE_ADMIN");
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(EmployeeApiException.class, resolver::requireManager).getStatus());
    }

    @Test
    void anAdminWhoIsAnEmployeeIsRefusedEvenWithThePermission() {
        User u = admin(3, "Employee Management");
        when(profiles.existsByUserId(3L)).thenReturn(true);
        loggedInAs(u.getEmail(), "ROLE_ADMIN");
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(EmployeeApiException.class, resolver::requireManager).getStatus());
    }

    @Test
    void onlyTheSuperAdminPassesTheSuperAdminCheck() {
        User u = admin(4, "Employee Management");
        loggedInAs(u.getEmail(), "ROLE_ADMIN");
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(EmployeeApiException.class, resolver::requireSuperAdmin).getStatus());
    }

    @Test
    void merchantsAndFranchisesAreRefused() {
        for (String role : new String[]{"ROLE_MERCHANT", "ROLE_FRANCHISE", "ROLE_USER"}) {
            loggedInAs("m@x.in", role);
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(EmployeeApiException.class, resolver::requireManager).getStatus(), role);
        }
    }

    @Test
    void anAnonymousCallerIsRefused() {
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(EmployeeApiException.class, resolver::requireManager).getStatus());
    }
}
