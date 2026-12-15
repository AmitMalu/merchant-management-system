package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Users.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Called for every authenticated request (from JwtAuthFilter) to stop an employee's session when their shift has
 * ended or the account was deactivated. The answer is cached for a short time so most requests cost no extra lookup,
 * and the cache is cleared at once when an admin changes the employee.
 *
 * Only users with the role ADMIN are looked at; everyone else returns immediately.
 */
@Component
public class EmployeeSessionGuard {

    private static final Logger log = LoggerFactory.getLogger(EmployeeSessionGuard.class);

    private record Cached(Optional<ShiftPolicyService.Access> access, long checkedAtMillis) {
    }

    private final ShiftPolicyService shiftPolicyService;
    private final ConcurrentHashMap<Integer, Cached> cache = new ConcurrentHashMap<>();
    private final long ttlMillis;

    @Autowired
    public EmployeeSessionGuard(ShiftPolicyService shiftPolicyService,
                                @Value("${employee.session.cache-seconds:60}") int cacheSeconds) {
        this.shiftPolicyService = shiftPolicyService;
        this.ttlMillis = Math.max(0, cacheSeconds) * 1000L;
    }

    /** The message to send back (HTTP 401) when the session must end, or null when the request may go on. */
    public String denialReason(User user) {
        if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
            return null;
        }
        try {
            long now = System.currentTimeMillis();
            Cached cached = cache.get(user.getId());
            if (cached == null || isStale(cached, now)) {
                cached = new Cached(shiftPolicyService.checkUser(user), now);
                cache.put(user.getId(), cached);
            }
            return cached.access().filter(a -> !a.allowed()).map(ShiftPolicyService.Access::message).orElse(null);
        } catch (Exception e) {
            // A failing lookup must not log every employee out; the login itself already applied the rules.
            log.error("Employee session check failed for {}: {}", user.getEmail(), e.getMessage());
            return null;
        }
    }

    /** Forget what we know about this user (after a status, shift or override change). */
    public void invalidate(int userId) {
        cache.remove(userId);
    }

    private boolean isStale(Cached cached, long now) {
        if (now - cached.checkedAtMillis() >= ttlMillis) {
            return true;
        }
        // allowed until a known moment: re-check once that moment has passed
        return cached.access()
                .filter(ShiftPolicyService.Access::allowed)
                .map(ShiftPolicyService.Access::sessionEndMillis)
                .map(end -> now > end)
                .orElse(false);
    }
}
