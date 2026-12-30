package com.project2.ism.Service.Invoice;

import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Who is calling an Invoice API and whether they may. The caller comes from the signed login, never from the request.
 *
 * - "Invoice Management": see, create, issue and delete draft invoices. SUPER_ADMIN always; an ADMIN (or employee)
 *   who was given the permission.
 * - The company details printed on invoices: the same, but not an employee.
 * - Returning a credit note's amount to a wallet moves money: it also needs "Wallet Adjustment".
 */
@Component
public class InvoiceCallerResolver {

    public static final String PERMISSION = "Invoice Management";
    public static final String WALLET_PERMISSION = "Wallet Adjustment";

    /** May this caller put money into a wallet? The same people who may use the Wallet Adjustment screen. */
    public boolean canAdjustWallet() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            return false;
        }
        if (hasRole(auth, "ROLE_SUPER_ADMIN")) {
            return true;
        }
        return hasRole(auth, "ROLE_ADMIN") && userRepository.findByEmail(auth.getName())
                .map(u -> u.getPermissions().stream().map(Permission::getName)
                        .anyMatch(n -> n != null && WALLET_PERMISSION.equalsIgnoreCase(n.trim())))
                .orElse(false);
    }

    private final UserRepository userRepository;
    private final EmployeeProfileRepository profileRepository;

    public InvoiceCallerResolver(UserRepository userRepository, EmployeeProfileRepository profileRepository) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
    }

    /** @return the caller's email */
    public String requireHandler() {
        return resolve(false);
    }

    public String requireSettingsEditor() {
        return resolve(true);
    }

    private String resolve(boolean notAnEmployee) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || "anonymousUser".equals(auth.getName())) {
            throw InvoiceApiException.unauthorized("Please log in again.");
        }
        String email = auth.getName();
        if (hasRole(auth, "ROLE_SUPER_ADMIN")) {
            return email;
        }
        if (!hasRole(auth, "ROLE_ADMIN")) {
            throw InvoiceApiException.forbidden("Only the SuperAdmin or an Admin with the " + PERMISSION
                    + " permission can do this.");
        }
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> InvoiceApiException.unauthorized("Please log in again."));
        boolean granted = user.getPermissions().stream().map(Permission::getName)
                .anyMatch(n -> n != null && PERMISSION.equalsIgnoreCase(n.trim()));
        if (!granted) {
            throw InvoiceApiException.forbidden("You do not have the " + PERMISSION + " permission.");
        }
        if (notAnEmployee && profileRepository.findByUserId((long) user.getId()).isPresent()) {
            throw InvoiceApiException.forbidden("Only the SuperAdmin or an Admin can change the company details.");
        }
        return email;
    }

    private static boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }
}
