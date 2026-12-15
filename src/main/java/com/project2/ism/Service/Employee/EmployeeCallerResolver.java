package com.project2.ism.Service.Employee;

import com.project2.ism.Exception.EmployeeApiException;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Works out who is calling an Employee Management API and whether they may.
 *
 * Allowed: the SUPER_ADMIN, and an ADMIN who was given the "Employee Management" permission and is not themselves an
 * employee. The caller comes from the signed JWT (SecurityContext), so it cannot be edited by the caller. This is
 * a real server-side permission check, not only a hidden menu.
 */
@Component
public class EmployeeCallerResolver {

    public static final String MANAGE_PERMISSION = "Employee Management";

    public record Caller(String email, boolean superAdmin) {
    }

    private final UserRepository userRepository;
    private final EmployeeProfileRepository profileRepository;

    @Autowired
    public EmployeeCallerResolver(UserRepository userRepository, EmployeeProfileRepository profileRepository) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
    }

    public Caller requireManager() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || "anonymousUser".equals(auth.getName())) {
            throw EmployeeApiException.unauthorized("Please log in again.");
        }
        String email = auth.getName();
        boolean superAdmin = hasRole(auth, "ROLE_SUPER_ADMIN");
        if (superAdmin) {
            return new Caller(email, true);
        }
        if (!hasRole(auth, "ROLE_ADMIN")) {
            throw EmployeeApiException.forbidden("Only the SuperAdmin or an Admin with the Employee Management permission can do this.");
        }

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> EmployeeApiException.unauthorized("Please log in again."));
        boolean granted = user.getPermissions().stream().map(Permission::getName)
                .anyMatch(n -> MANAGE_PERMISSION.equalsIgnoreCase(n.trim()));
        if (!granted || profileRepository.existsByUserId((long) user.getId())) {
            throw EmployeeApiException.forbidden("You do not have the Employee Management permission.");
        }
        return new Caller(email, false);
    }

    public Caller requireSuperAdmin() {
        Caller caller = requireManager();
        if (!caller.superAdmin()) {
            throw EmployeeApiException.forbidden("Only the SuperAdmin can do this.");
        }
        return caller;
    }

    private static boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }
}
