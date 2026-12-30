package com.project2.ism.Service.AdminServices;

import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * "Is the caller the SuperAdmin, or an Admin who was given this permission?" For endpoints that move money. Checked on
 * the server, because hiding a menu does not stop a direct request; the caller comes from the signed login only.
 */
@Component
public class AdminPermissionCheck {

    private final UserRepository userRepository;

    public AdminPermissionCheck(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public boolean allows(String permission) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            return false;
        }
        if (hasRole(auth, "ROLE_SUPER_ADMIN")) {
            return true;
        }
        return hasRole(auth, "ROLE_ADMIN") && userRepository.findByEmail(auth.getName())
                .map(user -> user.getPermissions().stream().map(Permission::getName)
                        .anyMatch(name -> name != null && permission.equalsIgnoreCase(name.trim())))
                .orElse(false);
    }

    private static boolean hasRole(Authentication auth, String role) {
        return auth.getAuthorities().stream().anyMatch(a -> role.equals(a.getAuthority()));
    }
}
