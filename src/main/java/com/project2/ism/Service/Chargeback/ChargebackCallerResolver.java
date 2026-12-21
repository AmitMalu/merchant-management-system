package com.project2.ism.Service.Chargeback;

import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Works out who is calling an admin Chargeback API and whether they may. The caller comes from the signed JWT
 * (SecurityContext), never from the request, and the permission is checked on the server, not only hidden in a menu.
 *
 * - "Chargeback Management": open and handle cases, ask the merchant, write to the bank. SUPER_ADMIN always; an ADMIN
 *   (or an employee, which is an ADMIN login) who was given the permission.
 * - "Chargeback Resolve": settle or reject a case (moves money) and cancel a case. SUPER_ADMIN, or an ADMIN who was given
 *   the permission and is NOT an employee. Employees can never hold it (employee.blocked-permissions).
 */
@Component
public class ChargebackCallerResolver {

    public static final String MANAGE_PERMISSION = "Chargeback Management";
    public static final String RESOLVE_PERMISSION = "Chargeback Resolve";

    public record Caller(Long userId, String email, String name, boolean superAdmin, boolean employee) {
    }

    private final UserRepository userRepository;
    private final EmployeeProfileRepository profileRepository;

    @Autowired
    public ChargebackCallerResolver(UserRepository userRepository, EmployeeProfileRepository profileRepository) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
    }

    public Caller requireHandler() {
        return resolve(MANAGE_PERMISSION, false);
    }

    public Caller requireApprover() {
        return resolve(RESOLVE_PERMISSION, true);
    }

    /** For the screen only: may this caller approve money? The server still checks in requireApprover(). */
    public boolean canApprove() {
        try {
            requireApprover();
            return true;
        } catch (ChargebackApiException e) {
            return false;
        }
    }

    private Caller resolve(String permission, boolean notAnEmployee) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || "anonymousUser".equals(auth.getName())) {
            throw ChargebackApiException.unauthorized("Please log in again.");
        }
        String email = auth.getName();
        boolean superAdmin = hasRole(auth, "ROLE_SUPER_ADMIN");
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> ChargebackApiException.unauthorized("Please log in again."));
        Optional<EmployeeProfile> profile = profileRepository.findByUserId((long) user.getId());
        String name = profile.map(EmployeeProfile::getFullName).filter(n -> n != null && !n.isBlank()).orElse(email);

        if (superAdmin) {
            return new Caller((long) user.getId(), email, name, true, false);
        }
        if (!hasRole(auth, "ROLE_ADMIN")) {
            throw ChargebackApiException.forbidden("Only the SuperAdmin or an Admin with the " + permission
                    + " permission can do this.");
        }
        boolean granted = user.getPermissions().stream().map(Permission::getName)
                .anyMatch(n -> n != null && permission.equalsIgnoreCase(n.trim()));
        if (!granted) {
            throw ChargebackApiException.forbidden("You do not have the " + permission + " permission.");
        }
        if (notAnEmployee && profile.isPresent()) {
            throw ChargebackApiException.forbidden("Only the SuperAdmin or an Admin can approve money for a chargeback case.");
        }
        return new Caller((long) user.getId(), email, name, false, profile.isPresent());
    }

    private static boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }
}
