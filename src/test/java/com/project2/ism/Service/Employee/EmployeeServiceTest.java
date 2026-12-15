package com.project2.ism.Service.Employee;

import com.project2.ism.DTO.Employee.EmployeeDtos.*;
import com.project2.ism.Exception.EmployeeApiException;
import com.project2.ism.Model.Employee.*;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmployeeServiceTest {

    private static final EmployeeCallerResolver.Caller SUPER_ADMIN = new EmployeeCallerResolver.Caller("boss@x.in", true);

    private EmployeeProfileRepository profileRepository;
    private EmployeeShiftOverrideRepository overrideRepository;
    private DepartmentMasterRepository departmentRepository;
    private ShiftMasterRepository shiftRepository;
    private UserRepository userRepository;
    private PermissionRepository permissionRepository;
    private PasswordEncoder passwordEncoder;
    private EmployeeNotificationService notificationService;
    private EmployeeSessionGuard sessionGuard;
    private EmployeeCallerResolver callerResolver;

    private EmployeeService service;
    private DepartmentMaster operations;
    private ShiftMaster morning;

    @BeforeEach
    void setUp() {
        profileRepository = mock(EmployeeProfileRepository.class);
        overrideRepository = mock(EmployeeShiftOverrideRepository.class);
        departmentRepository = mock(DepartmentMasterRepository.class);
        shiftRepository = mock(ShiftMasterRepository.class);
        userRepository = mock(UserRepository.class);
        permissionRepository = mock(PermissionRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        notificationService = mock(EmployeeNotificationService.class);
        sessionGuard = mock(EmployeeSessionGuard.class);
        callerResolver = mock(EmployeeCallerResolver.class);

        service = new EmployeeService(profileRepository, overrideRepository, departmentRepository, shiftRepository,
                userRepository, permissionRepository, passwordEncoder, notificationService, sessionGuard, callerResolver);
        ReflectionTestUtils.setField(service, "timezone", "Asia/Kolkata");
        ReflectionTestUtils.setField(service, "passwordExpiryDays", 90);
        ReflectionTestUtils.setField(service, "blockedPermissions", List.of("Employee Management", "Admin Management"));

        operations = department(1L, "OPS", "Operations", "Customer List|Reports", DepartmentScopeType.EMPLOYEE);
        morning = shift(2L);

        when(callerResolver.requireManager()).thenReturn(SUPER_ADMIN);
        when(departmentRepository.findById(1L)).thenReturn(Optional.of(operations));
        when(shiftRepository.findById(2L)).thenReturn(Optional.of(morning));
        when(passwordEncoder.encode(anyString())).thenReturn("HASHED");
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            if (u.getId() == 0) {
                u.setId(7);
            }
            return u;
        });
        when(profileRepository.highestEmployeeNumber()).thenReturn(0);
        when(profileRepository.save(any(EmployeeProfile.class))).thenAnswer(i -> i.getArgument(0));
        // every name is known except "Nope"
        when(permissionRepository.findByNameIn(anyList())).thenAnswer(i -> {
            List<String> names = i.getArgument(0);
            return names.stream().filter(n -> !"Nope".equals(n)).map(n -> new Permission(n, n)).toList();
        });
        when(notificationService.sendTemporaryPassword(any(), anyString(), anyBoolean())).thenReturn(true);
    }

    // ------------------------------------------------------------------------------------ builders

    private static DepartmentMaster department(Long id, String code, String name, String preset, DepartmentScopeType scope) {
        DepartmentMaster d = new DepartmentMaster();
        d.setId(id);
        d.setCode(code);
        d.setName(name);
        d.setDefaultPermissions(preset);
        d.setActive(true);
        d.getScopes().add(scope);
        return d;
    }

    private static ShiftMaster shift(Long id) {
        ShiftMaster s = new ShiftMaster();
        s.setId(id);
        s.setCode("MORNING");
        s.setName("Morning");
        s.setStartTime(LocalTime.of(9, 0));
        s.setEndTime(LocalTime.of(18, 0));
        s.setActive(true);
        return s;
    }

    private CreateEmployeeRequest request() {
        return new CreateEmployeeRequest("Rajesh Kumar", "Rajesh@UtsabPay.in", "9876543210", 1L, null, 2L,
                "Executive", null, null, null);
    }

    private EmployeeProfile existingProfile(EmployeeStatus status) {
        EmployeeProfile p = new EmployeeProfile();
        p.setId(10L);
        p.setUserId(7L);
        p.setEmployeeCode("SCS-EMP-00001");
        p.setFullName("Rajesh Kumar");
        p.setEmail("rajesh@utsabpay.in");
        p.setDepartment(operations);
        p.setShift(morning);
        p.setJoiningDate(LocalDate.of(2026, 12, 1));
        p.setStatus(status);
        p.setWeeklyOff("SUNDAY");
        when(profileRepository.findById(10L)).thenReturn(Optional.of(p));
        return p;
    }

    private User userFor(EmployeeProfile p) {
        User u = new User("rajesh@utsabpay.in", "OLD");
        u.setId(p.getUserId().intValue());
        u.setRole("ADMIN");
        u.setFirstLogin(false);
        when(userRepository.findById(p.getUserId())).thenReturn(Optional.of(u));
        return u;
    }

    private static Set<String> names(User u) {
        Set<String> out = new TreeSet<>();
        u.getPermissions().forEach(p -> out.add(p.getName()));
        return out;
    }

    // ------------------------------------------------------------------------------------ create

    @Test
    void createMakesAnAdminLoginWithTheDepartmentPermissionsAndTheProfile() {
        EmployeeActionResponse response = service.create(request());

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User user = userCaptor.getValue();
        assertEquals("rajesh@utsabpay.in", user.getEmail());              // lower-cased
        assertEquals("ADMIN", user.getRole());
        assertEquals("HASHED", user.getPassword());                       // only the hash is stored
        assertTrue(user.isFirstLogin());                                  // must choose their own password first
        assertNotNull(user.getPasswordExpiryDate());
        assertEquals(Set.of("Customer List", "Reports"), names(user));    // the department preset

        ArgumentCaptor<EmployeeProfile> profileCaptor = ArgumentCaptor.forClass(EmployeeProfile.class);
        verify(profileRepository).save(profileCaptor.capture());
        EmployeeProfile profile = profileCaptor.getValue();
        assertEquals(7L, profile.getUserId());
        assertEquals("SCS-EMP-00001", profile.getEmployeeCode());
        assertEquals("SUNDAY", profile.getWeeklyOff());                   // the default weekly off
        assertEquals(EmployeeStatus.ACTIVE, profile.getStatus());
        assertEquals("boss@x.in", profile.getCreatedBy());
        assertEquals(LocalDate.now(ZoneId.of("Asia/Kolkata")), profile.getJoiningDate());

        assertTrue(response.emailRequested());
        assertTrue(response.warnings().isEmpty());
        assertEquals("Rajesh Kumar", response.employee().name());
    }

    @Test
    void theNextEmployeeCodeFollowsTheHighestOne() {
        when(profileRepository.highestEmployeeNumber()).thenReturn(41);
        service.create(request());

        ArgumentCaptor<EmployeeProfile> profile = ArgumentCaptor.forClass(EmployeeProfile.class);
        verify(profileRepository).save(profile.capture());
        assertEquals("SCS-EMP-00042", profile.getValue().getEmployeeCode());
    }

    @Test
    void theTemporaryPasswordIsEmailedAndNeverReturnedOrStoredInPlainText() {
        EmployeeActionResponse response = service.create(request());

        ArgumentCaptor<String> plain = ArgumentCaptor.forClass(String.class);
        verify(notificationService).sendTemporaryPassword(any(EmployeeProfile.class), plain.capture(), eq(false));
        assertEquals(12, plain.getValue().length());
        assertNotEquals("HASHED", plain.getValue());
        verify(passwordEncoder).encode(plain.getValue());
        assertFalse(response.toString().contains(plain.getValue()));
    }

    @Test
    void extraAndRemovedPermissionsAreAppliedOnTopOfThePreset() {
        CreateEmployeeRequest r = new CreateEmployeeRequest("Rajesh Kumar", "rajesh@utsabpay.in", "9876543210", 1L,
                LocalDate.now(), 2L, null, List.of("SATURDAY", "SUNDAY"), List.of("Vendor List"), List.of("Reports"));

        service.create(r);

        ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(user.capture());
        assertEquals(Set.of("Customer List", "Vendor List"), names(user.getValue()));

        ArgumentCaptor<EmployeeProfile> profile = ArgumentCaptor.forClass(EmployeeProfile.class);
        verify(profileRepository).save(profile.capture());
        assertEquals("SATURDAY,SUNDAY", profile.getValue().getWeeklyOff());
        assertEquals("Vendor List", profile.getValue().getExtraPermissions());
        assertEquals("Reports", profile.getValue().getRemovedPermissions());
    }

    @Test
    void aPermissionThatCanNeverBeDelegatedIsRefusedAndNothingIsSaved() {
        CreateEmployeeRequest r = new CreateEmployeeRequest("Rajesh Kumar", "rajesh@utsabpay.in", "9876543210", 1L,
                null, 2L, null, null, List.of("Employee Management"), null);

        EmployeeApiException e = assertThrows(EmployeeApiException.class, () -> service.create(r));

        assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
        assertTrue(e.getFieldMessages().get(0).startsWith("extraPermissions"));
        verify(userRepository, never()).save(any());
        verify(profileRepository, never()).save(any());
    }

    @Test
    void anUnknownPermissionNameIsRefused() {
        CreateEmployeeRequest r = new CreateEmployeeRequest("Rajesh Kumar", "rajesh@utsabpay.in", "9876543210", 1L,
                null, 2L, null, null, List.of("Nope"), null);
        EmployeeApiException e = assertThrows(EmployeeApiException.class, () -> service.create(r));
        assertTrue(e.getFieldMessages().get(0).contains("unknown permission"));
    }

    @Test
    void badInputGivesOneMessagePerField() {
        CreateEmployeeRequest r = new CreateEmployeeRequest("R", "not-an-email", "12345", null, null, null, null,
                List.of("FUNDAY"), null, null);

        EmployeeApiException e = assertThrows(EmployeeApiException.class, () -> service.create(r));

        String all = String.join(" | ", e.getFieldMessages());
        for (String field : List.of("name:", "email:", "mobileNumber:", "departmentId:", "shiftId:", "weeklyOff:")) {
            assertTrue(all.contains(field), field + " missing in " + all);
        }
    }

    @Test
    void anEmailThatIsAlreadyUsedIsRefused() {
        when(userRepository.findByEmail("rajesh@utsabpay.in")).thenReturn(Optional.of(new User("rajesh@utsabpay.in", "x")));

        EmployeeApiException e = assertThrows(EmployeeApiException.class, () -> service.create(request()));

        assertTrue(e.getFieldMessages().get(0).startsWith("email"));
        verify(profileRepository, never()).save(any());
    }

    @Test
    void aDepartmentWithoutTheEmployeeTagCannotBeUsed() {
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department(3L, "RISK", "Risk", null, DepartmentScopeType.CHARGEBACK)));
        CreateEmployeeRequest r = new CreateEmployeeRequest("Rajesh Kumar", "rajesh@utsabpay.in", "9876543210", 3L,
                null, 2L, null, null, null, null);

        EmployeeApiException e = assertThrows(EmployeeApiException.class, () -> service.create(r));

        assertTrue(e.getFieldMessages().get(0).startsWith("departmentId"));
    }

    @Test
    void aCallerWhoMayNotManageEmployeesCreatesNothing() {
        when(callerResolver.requireManager()).thenThrow(EmployeeApiException.forbidden("no"));

        assertThrows(EmployeeApiException.class, () -> service.create(request()));

        verifyNoInteractions(userRepository, profileRepository);
    }

    // ------------------------------------------------------------------------------------ status

    @Test
    void deactivatingSetsTheExitDateAndEndsTheRunningSession() {
        EmployeeProfile p = existingProfile(EmployeeStatus.ACTIVE);
        userFor(p);

        EmployeeResponse response = service.changeStatus(10L, new StatusChangeRequest("INACTIVE", null, "left"));

        assertEquals("INACTIVE", response.status());
        assertEquals(LocalDate.now(ZoneId.of("Asia/Kolkata")), p.getExitDate());
        verify(sessionGuard).invalidate(7);
    }

    @Test
    void reactivatingClearsTheExitDate() {
        EmployeeProfile p = existingProfile(EmployeeStatus.INACTIVE);
        p.setExitDate(LocalDate.of(2026, 12, 5));
        userFor(p);

        service.changeStatus(10L, new StatusChangeRequest("ACTIVE", null, null));

        assertEquals(EmployeeStatus.ACTIVE, p.getStatus());
        assertNull(p.getExitDate());
    }

    @Test
    void anUnknownStatusIsRefused() {
        existingProfile(EmployeeStatus.ACTIVE);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(EmployeeApiException.class,
                () -> service.changeStatus(10L, new StatusChangeRequest("GONE", null, null))).getStatus());
    }

    // ------------------------------------------------------------------------------------ password

    @Test
    void resetPasswordGivesANewTemporaryPasswordAndForcesAChange() {
        EmployeeProfile p = existingProfile(EmployeeStatus.ACTIVE);
        User u = userFor(p);
        when(passwordEncoder.encode(anyString())).thenReturn("NEW-HASH");

        EmployeeActionResponse response = service.resetPassword(10L);

        assertEquals("NEW-HASH", u.getPassword());
        assertTrue(u.isFirstLogin());
        verify(notificationService).sendTemporaryPassword(eq(p), anyString(), eq(true));
        assertTrue(response.emailRequested());
    }

    @Test
    void aPasswordCannotBeResetForAnEmployeeWhoIsNotActive() {
        existingProfile(EmployeeStatus.SUSPENDED);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(EmployeeApiException.class, () -> service.resetPassword(10L)).getStatus());
        verifyNoInteractions(notificationService);
    }

    // ------------------------------------------------------------------------------------ permissions

    @Test
    void permissionChangesAreStoredAsExtraAndRemovedAndTheLoginIsUpdated() {
        EmployeeProfile p = existingProfile(EmployeeStatus.ACTIVE);
        User u = userFor(p);

        EmployeeResponse response = service.updatePermissions(10L,
                new PermissionOverrideRequest(List.of("Vendor List"), List.of("Customer List")));

        assertEquals(Set.of("Reports", "Vendor List"), names(u));
        assertEquals(List.of("Reports", "Vendor List"), response.permissions());
        assertEquals(List.of("Customer List", "Reports"), response.presetPermissions());
        assertEquals(List.of("Vendor List"), response.extraPermissions());
        assertEquals(List.of("Customer List"), response.removedPermissions());
    }

    @Test
    void changingTheDepartmentAppliesThePresetAndKeepsTheManualChanges() {
        EmployeeProfile p = existingProfile(EmployeeStatus.ACTIVE);
        p.setExtraPermissions("Vendor List");
        User u = userFor(p);
        DepartmentMaster accounts = department(4L, "ACCOUNTS", "Accounts", "Prefund Authorization|Batch Status", DepartmentScopeType.EMPLOYEE);
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(accounts));

        EmployeeActionResponse response = service.update(10L, new UpdateEmployeeRequest(null, null, null, 4L, null, null, null, null));

        assertEquals(Set.of("Prefund Authorization", "Batch Status", "Vendor List"), names(u));
        assertEquals("ACCOUNTS", response.employee().departmentCode());
        assertTrue(response.warnings().get(0).contains("manual permission changes were kept"));
        verify(sessionGuard).invalidate(7);
    }

    // ------------------------------------------------------------------------------------ shift override

    @Test
    void aShiftOverrideForADayInThePastIsRefused() {
        existingProfile(EmployeeStatus.ACTIVE);
        LocalDate yesterday = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(1);

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(EmployeeApiException.class,
                () -> service.addShiftOverride(10L, new ShiftOverrideRequest(yesterday, null, null, "x"))).getStatus());
        verify(overrideRepository, never()).save(any());
    }

    @Test
    void aValidShiftOverrideIsSavedAndTheSessionCacheIsCleared() {
        existingProfile(EmployeeStatus.ACTIVE);
        LocalDate tomorrow = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1);
        when(overrideRepository.save(any(EmployeeShiftOverride.class))).thenAnswer(i -> i.getArgument(0));

        ShiftOverrideResponse response = service.addShiftOverride(10L,
                new ShiftOverrideRequest(tomorrow, LocalTime.of(19, 0), LocalTime.of(22, 0), "month end"));

        assertEquals(tomorrow, response.date());
        assertEquals("boss@x.in", response.grantedBy());
        verify(sessionGuard).invalidate(7);
    }
}
