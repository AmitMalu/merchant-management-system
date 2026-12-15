package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Employee.EmployeeShiftOverride;
import com.project2.ism.Model.Employee.EmployeeStatus;
import com.project2.ism.Model.Employee.ShiftMaster;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.EmployeeShiftOverrideRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ShiftPolicyServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private EmployeeProfileRepository profiles;
    private EmployeeShiftOverrideRepository overrides;

    @BeforeEach
    void setUp() {
        profiles = mock(EmployeeProfileRepository.class);
        overrides = mock(EmployeeShiftOverrideRepository.class);
        when(overrides.findByEmployeeIdAndOverrideDate(any(), any())).thenReturn(List.of());
    }

    /** 2026-12-14 is a Monday. */
    private ShiftPolicyService serviceAt(int day, int hour, int minute) {
        Clock clock = Clock.fixed(LocalDateTime.of(2026, 12, day, hour, minute).atZone(IST).toInstant(), IST);
        return new ShiftPolicyService(profiles, overrides, clock, 15);
    }

    private EmployeeProfile employee(EmployeeStatus status) {
        ShiftMaster shift = new ShiftMaster();
        shift.setName("Morning");
        shift.setStartTime(LocalTime.of(9, 0));
        shift.setEndTime(LocalTime.of(18, 0));

        EmployeeProfile p = new EmployeeProfile();
        p.setId(7L);
        p.setUserId(5L);
        p.setShift(shift);
        p.setStatus(status);
        p.setWeeklyOff("SUNDAY");
        when(profiles.findByUserId(5L)).thenReturn(Optional.of(p));
        return p;
    }

    private static User user(int id, String role) {
        User u = new User();
        u.setId(id);
        u.setEmail("u@x.in");
        u.setRole(role);
        return u;
    }

    @Test
    void anAdminWithoutAProfileIsNotRestricted() {
        when(profiles.findByUserId(9L)).thenReturn(Optional.empty());
        assertTrue(serviceAt(14, 23, 0).checkUser(user(9, "ADMIN")).isEmpty());
    }

    @Test
    void otherRolesAreNeverChecked() {
        assertTrue(serviceAt(14, 23, 0).checkUser(user(5, "MERCHANT")).isEmpty());
        assertTrue(serviceAt(14, 23, 0).checkUser(user(5, "SUPER_ADMIN")).isEmpty());
        verifyNoInteractions(profiles);
    }

    @Test
    void anActiveEmployeeInsideTheShiftIsAllowedUntilTheShiftEndPlusGrace() {
        employee(EmployeeStatus.ACTIVE);
        ShiftPolicyService.Access access = serviceAt(14, 10, 0).checkUser(user(5, "ADMIN")).orElseThrow();
        assertTrue(access.allowed());
        assertEquals(LocalDateTime.of(2026, 12, 14, 18, 15).atZone(IST).toInstant().toEpochMilli(), access.sessionEndMillis());
    }

    @Test
    void outsideTheShiftIsRefused() {
        employee(EmployeeStatus.ACTIVE);
        ShiftPolicyService.Access access = serviceAt(14, 20, 0).checkUser(user(5, "ADMIN")).orElseThrow();
        assertFalse(access.allowed());
        assertTrue(access.message().contains("outside your shift"));
    }

    @Test
    void anInactiveOrSuspendedEmployeeIsRefusedEvenInsideTheShift() {
        employee(EmployeeStatus.INACTIVE);
        ShiftPolicyService.Access inactive = serviceAt(14, 10, 0).checkUser(user(5, "ADMIN")).orElseThrow();
        assertFalse(inactive.allowed());
        assertTrue(inactive.message().contains("inactive"));

        employee(EmployeeStatus.SUSPENDED);
        assertFalse(serviceAt(14, 10, 0).checkUser(user(5, "ADMIN")).orElseThrow().allowed());
    }

    @Test
    void aWholeDayOverrideAllowsLoginOnTheWeeklyOff() {
        employee(EmployeeStatus.ACTIVE);
        EmployeeShiftOverride o = new EmployeeShiftOverride();
        o.setEmployeeId(7L);
        o.setOverrideDate(LocalDate.of(2026, 12, 13)); // Sunday
        when(overrides.findByEmployeeIdAndOverrideDate(eq(7L), eq(LocalDate.of(2026, 12, 13)))).thenReturn(List.of(o));

        ShiftPolicyService.Access access = serviceAt(13, 11, 0).checkUser(user(5, "ADMIN")).orElseThrow();
        assertTrue(access.allowed());
        assertNull(access.message());
    }

    @Test
    void theTokenNeverOutlivesTheShift() {
        employee(EmployeeStatus.ACTIVE);
        long oneHourLater = LocalDateTime.of(2026, 12, 14, 18, 40).atZone(IST).toInstant().toEpochMilli();
        long shiftEnd = LocalDateTime.of(2026, 12, 14, 18, 15).atZone(IST).toInstant().toEpochMilli();
        assertEquals(shiftEnd, serviceAt(14, 17, 40).capTokenExpiry(user(5, "ADMIN"), oneHourLater));
    }

    @Test
    void theTokenKeepsItsNormalExpiryWhenTheShiftEndsLaterOrThereIsNoShift() {
        employee(EmployeeStatus.ACTIVE);
        long normal = LocalDateTime.of(2026, 12, 14, 10, 30).atZone(IST).toInstant().toEpochMilli();
        assertEquals(normal, serviceAt(14, 10, 0).capTokenExpiry(user(5, "ADMIN"), normal));
        assertEquals(normal, serviceAt(14, 10, 0).capTokenExpiry(user(5, "MERCHANT"), normal));
    }

    @Test
    void aFailureWhileCappingNeverBreaksTheLogin() {
        when(profiles.findByUserId(any())).thenThrow(new RuntimeException("database down"));
        assertEquals(12345L, serviceAt(14, 10, 0).capTokenExpiry(user(5, "ADMIN"), 12345L));
    }
}
