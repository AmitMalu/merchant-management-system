package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Employee.EmployeeShiftOverride;
import com.project2.ism.Model.Employee.EmployeeStatus;
import com.project2.ism.Model.Employee.ShiftMaster;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.EmployeeShiftOverrideRepository;
import com.project2.ism.util.ShiftRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Login rules for employees: status, shift, weekly off and one-day overrides.
 *
 * Only users that have an employee profile are subject to it. SuperAdmin, merchants, franchises and ordinary Admin
 * Team members (admins without a profile) are never limited by shifts.
 */
@Service
public class ShiftPolicyService {

    private static final Logger log = LoggerFactory.getLogger(ShiftPolicyService.class);

    /** Result for an employee; sessionEndMillis is when the session has to end (null = no limit). */
    public record Access(boolean allowed, String message, Long sessionEndMillis) {
        static Access allow(Long sessionEndMillis) {
            return new Access(true, null, sessionEndMillis);
        }

        static Access deny(String message) {
            return new Access(false, message, null);
        }
    }

    private final EmployeeProfileRepository profileRepository;
    private final EmployeeShiftOverrideRepository overrideRepository;
    private final Clock clock;
    private final int graceMinutes;

    @Autowired
    public ShiftPolicyService(EmployeeProfileRepository profileRepository,
                              EmployeeShiftOverrideRepository overrideRepository,
                              @Value("${employee.shift.timezone:Asia/Kolkata}") String timezone,
                              @Value("${employee.shift.grace-minutes:15}") int graceMinutes) {
        this(profileRepository, overrideRepository, Clock.system(ZoneId.of(timezone)), graceMinutes);
    }

    ShiftPolicyService(EmployeeProfileRepository profileRepository,
                       EmployeeShiftOverrideRepository overrideRepository,
                       Clock clock,
                       int graceMinutes) {
        this.profileRepository = profileRepository;
        this.overrideRepository = overrideRepository;
        this.clock = clock;
        this.graceMinutes = graceMinutes;
    }

    /** Empty when the user is not an employee (nothing to restrict). */
    public Optional<Access> checkUser(User user) {
        if (user == null || user.getRole() == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
            return Optional.empty();
        }
        return profileRepository.findByUserId((long) user.getId()).map(this::evaluate);
    }

    private Access evaluate(EmployeeProfile profile) {
        if (profile.getStatus() != EmployeeStatus.ACTIVE) {
            return Access.deny("Your employee account is " + profile.getStatus().name().toLowerCase(Locale.ROOT)
                    + ". Contact your admin.");
        }

        ShiftMaster shift = profile.getShift();
        LocalDateTime now = LocalDateTime.now(clock);

        List<ShiftRules.DayOverride> overrides = overrideRepository
                .findByEmployeeIdAndOverrideDate(profile.getId(), now.toLocalDate())
                .stream()
                .map(this::toRule)
                .toList();

        ShiftRules.ShiftSpec spec = new ShiftRules.ShiftSpec(
                ShiftRules.label(shift.getName(), shift.isAlwaysOpen(), shift.getStartTime(), shift.getEndTime()),
                shift.isAlwaysOpen(), shift.getStartTime(), shift.getEndTime());

        ShiftRules.Decision decision = ShiftRules.evaluate(
                spec, ShiftRules.parseWeeklyOff(profile.getWeeklyOff()), overrides, now, graceMinutes);

        if (!decision.allowed()) {
            return Access.deny(decision.reason());
        }
        Long endMillis = decision.windowEnd() == null
                ? null
                : decision.windowEnd().atZone(clock.getZone()).toInstant().toEpochMilli();
        return Access.allow(endMillis);
    }

    private ShiftRules.DayOverride toRule(EmployeeShiftOverride o) {
        return new ShiftRules.DayOverride(o.getAllowedFrom(), o.getAllowedTo());
    }

    /**
     * The expiry of a new login token: the normal expiry, but never later than the end of the employee's shift
     * (plus grace).
     */
    public long capTokenExpiry(User user, long normalExpiryMillis) {
        try {
            Optional<Access> access = checkUser(user);
            if (access.isPresent() && access.get().allowed() && access.get().sessionEndMillis() != null) {
                return Math.min(normalExpiryMillis, access.get().sessionEndMillis());
            }
        } catch (Exception e) {
            // the shift was already checked at login; a failure here must not break the login itself
            log.error("Could not cap the token expiry for {}: {}", user == null ? null : user.getEmail(), e.getMessage());
        }
        return normalExpiryMillis;
    }
}
