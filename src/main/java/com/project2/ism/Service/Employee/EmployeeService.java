package com.project2.ism.Service.Employee;

import com.project2.ism.DTO.Employee.EmployeeDtos.*;
import com.project2.ism.Exception.EmployeeApiException;
import com.project2.ism.Model.Employee.*;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.*;
import com.project2.ism.util.PermissionNames;
import com.project2.ism.util.ShiftRules;
import com.project2.ism.util.TemporaryPassword;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Employee Management: an employee is an admin login (users, role ADMIN) with a department, a shift and an employee
 * code. Allowed for the SuperAdmin and for an Admin who holds the "Employee Management" permission.
 */
@Service
public class EmployeeService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeService.class);

    private static final Pattern NAME = Pattern.compile("^\\p{L}[\\p{L} .'-]{1,99}$");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern MOBILE = Pattern.compile("^\\d{10}$");
    private static final String CODE_PREFIX = "SCS-EMP-";
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_OVERRIDE_DAYS_AHEAD = 30;
    private static final Object CODE_LOCK = new Object();

    private final EmployeeProfileRepository profileRepository;
    private final EmployeeShiftOverrideRepository overrideRepository;
    private final DepartmentMasterRepository departmentRepository;
    private final ShiftMasterRepository shiftRepository;
    private final UserRepository userRepository;
    private final PermissionRepository permissionRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmployeeNotificationService notificationService;
    private final EmployeeSessionGuard sessionGuard;
    private final EmployeeCallerResolver callerResolver;

    @Value("${employee.shift.timezone:Asia/Kolkata}")
    private String timezone;

    @Value("${security.password.expiry-days:90}")
    private int passwordExpiryDays;

    /** Permission names an employee can never be given. */
    @Value("${employee.blocked-permissions:Employee Management,Admin Management}")
    private List<String> blockedPermissions;

    /**
     * The merchant project has no PasswordEncoder bean (UserService creates its own BCryptPasswordEncoder), so this
     * does the same: passwords are hashed exactly the way the login checks them.
     */
    @Autowired
    public EmployeeService(EmployeeProfileRepository profileRepository,
                           EmployeeShiftOverrideRepository overrideRepository,
                           DepartmentMasterRepository departmentRepository,
                           ShiftMasterRepository shiftRepository,
                           UserRepository userRepository,
                           PermissionRepository permissionRepository,
                           EmployeeNotificationService notificationService,
                           EmployeeSessionGuard sessionGuard,
                           EmployeeCallerResolver callerResolver) {
        this(profileRepository, overrideRepository, departmentRepository, shiftRepository, userRepository,
                permissionRepository, new BCryptPasswordEncoder(), notificationService, sessionGuard, callerResolver);
    }

    /** Same, with the encoder given (used by the tests). */
    EmployeeService(EmployeeProfileRepository profileRepository,
                    EmployeeShiftOverrideRepository overrideRepository,
                    DepartmentMasterRepository departmentRepository,
                    ShiftMasterRepository shiftRepository,
                    UserRepository userRepository,
                    PermissionRepository permissionRepository,
                    PasswordEncoder passwordEncoder,
                    EmployeeNotificationService notificationService,
                    EmployeeSessionGuard sessionGuard,
                    EmployeeCallerResolver callerResolver) {
        this.profileRepository = profileRepository;
        this.overrideRepository = overrideRepository;
        this.departmentRepository = departmentRepository;
        this.shiftRepository = shiftRepository;
        this.userRepository = userRepository;
        this.permissionRepository = permissionRepository;
        this.passwordEncoder = passwordEncoder;
        this.notificationService = notificationService;
        this.sessionGuard = sessionGuard;
        this.callerResolver = callerResolver;
    }

    // =========================================================================================== create

    @Transactional(rollbackFor = Exception.class)
    public EmployeeActionResponse create(CreateEmployeeRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }

        List<String> errors = new ArrayList<>();
        String name = clean(request.name());
        String email = clean(request.email()) == null ? null : clean(request.email()).toLowerCase(Locale.ROOT);
        String mobile = clean(request.mobileNumber());
        validateName(name, errors);
        validateEmail(email, errors);
        validateMobile(mobile, errors);
        validateDesignation(request.designation(), errors);

        DepartmentMaster department = resolveDepartment(request.departmentId(), errors);
        ShiftMaster shift = resolveShift(request.shiftId(), errors);
        LocalDate joiningDate = request.joiningDate() == null ? today() : request.joiningDate();
        validateJoiningDate(joiningDate, errors);
        List<String> weeklyOff = normalizeWeeklyOff(request.weeklyOff(), errors);

        Set<String> extra = PermissionNames.parse(request.extraPermissions());
        Set<String> removed = PermissionNames.parse(request.removedPermissions());
        validatePermissionNames(extra, "extraPermissions", errors);
        validatePermissionNames(removed, "removedPermissions", errors);

        if (errors.isEmpty() && userRepository.findByEmail(email).isPresent()) {
            errors.add("email: This email is already used by another user.");
        }
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        Set<String> effective = PermissionNames.effective(PermissionNames.parse(department.getDefaultPermissions()), extra, removed);
        String temporaryPassword = TemporaryPassword.generate();

        User user = new User(email, passwordEncoder.encode(temporaryPassword));
        user.setRole("ADMIN");
        user.setFirstLogin(true);                       // the portal makes them choose their own password at first login
        user.setPasswordLastChangedAt(LocalDateTime.now());
        user.setPasswordExpiryDate(LocalDateTime.now().plusDays(passwordExpiryDays));
        user.getPermissions().addAll(permissionsByName(effective));
        user = userRepository.save(user);

        EmployeeProfile profile = new EmployeeProfile();
        profile.setUserId((long) user.getId());
        profile.setEmployeeCode(nextEmployeeCode());
        profile.setFullName(name);
        profile.setEmail(email);
        profile.setMobileNumber(mobile);
        profile.setDepartment(department);
        profile.setShift(shift);
        profile.setDesignation(clean(request.designation()));
        profile.setJoiningDate(joiningDate);
        profile.setStatus(EmployeeStatus.ACTIVE);
        profile.setWeeklyOff(String.join(",", weeklyOff));
        profile.setExtraPermissions(PermissionNames.join(extra));
        profile.setRemovedPermissions(PermissionNames.join(removed));
        profile.setCreatedBy(caller.email());
        profile = profileRepository.save(profile);

        log.info("EMPLOYEE_CREATE by {}: {} user={} dept={}", caller.email(), profile.getEmployeeCode(), user.getId(), department.getCode());

        boolean emailRequested = notificationService.sendTemporaryPassword(profile, temporaryPassword, false);
        List<String> warnings = new ArrayList<>();
        if (!emailRequested) {
            warnings.add("The email with the temporary password could not be sent. Use \"Reset password\" to try again.");
        }
        return new EmployeeActionResponse(toResponse(profile, user), emailRequested, warnings);
    }

    // =========================================================================================== read

    @Transactional(readOnly = true)
    public EmployeePage list(int page, int size, String search, Long departmentId, String status, Long shiftId) {
        callerResolver.requireManager();

        EmployeeStatus statusFilter = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            statusFilter = parseStatus(status);
        }
        EmployeeStatus finalStatus = statusFilter;
        String like = search == null || search.isBlank() ? null : "%" + escapeLike(search.trim().toLowerCase(Locale.ROOT)) + "%";

        Specification<EmployeeProfile> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (departmentId != null) {
                p.add(cb.equal(root.get("department").get("id"), departmentId));
            }
            if (shiftId != null) {
                p.add(cb.equal(root.get("shift").get("id"), shiftId));
            }
            if (finalStatus != null) {
                p.add(cb.equal(root.get("status"), finalStatus));
            }
            if (like != null) {
                p.add(cb.or(
                        cb.like(cb.lower(root.get("fullName")), like, '\\'),
                        cb.like(cb.lower(root.get("employeeCode")), like, '\\'),
                        cb.like(cb.lower(root.get("email")), like, '\\'),
                        cb.like(root.get("mobileNumber"), like, '\\')));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };

        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "createdOn").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<EmployeeProfile> result = profileRepository.findAll(spec, pageable);
        return new EmployeePage(result.getContent().stream().map(p -> toResponse(p, null)).toList(),
                result.getTotalElements(), result.getTotalPages(), result.getNumber(), result.getSize());
    }

    @Transactional(readOnly = true)
    public EmployeeSummary summary() {
        callerResolver.requireManager();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : profileRepository.countByDepartment()) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        List<DepartmentCount> departments = departmentRepository.findActiveByScope(DepartmentScopeType.EMPLOYEE).stream()
                .map(d -> new DepartmentCount(d.getId(), d.getCode(), d.getName(), d.getDescription(),
                        counts.getOrDefault(d.getId(), 0L)))
                .toList();
        long active = profileRepository.countByStatus(EmployeeStatus.ACTIVE);
        long inactive = profileRepository.countByStatus(EmployeeStatus.INACTIVE);
        long suspended = profileRepository.countByStatus(EmployeeStatus.SUSPENDED);
        return new EmployeeSummary(active + inactive + suspended, active, inactive, suspended, departments);
    }

    @Transactional(readOnly = true)
    public EmployeeResponse get(Long id) {
        callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        return toResponse(profile, userRepository.findById(profile.getUserId()).orElse(null));
    }

    /** The permission tree to choose from (names the admin sidebar checks), without the ones employees can never get. */
    @Transactional(readOnly = true)
    public List<PermissionNode> permissionTree() {
        callerResolver.requireManager();
        Set<String> blocked = blockedNames();
        return permissionRepository.findAll().stream()
                .filter(p -> p.getParent() == null && !blocked.contains(p.getName().trim().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(Permission::getId))
                .map(p -> toNode(p, blocked))
                .toList();
    }

    // =========================================================================================== update

    @Transactional(rollbackFor = Exception.class)
    public EmployeeActionResponse update(Long id, UpdateEmployeeRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }
        User user = loadUser(profile);

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean permissionsChanged = false;

        if (request.name() != null) {
            String name = clean(request.name());
            validateName(name, errors);
            if (errors.isEmpty()) {
                profile.setFullName(name);
            }
        }
        if (request.email() != null) {
            String email = clean(request.email()) == null ? null : clean(request.email()).toLowerCase(Locale.ROOT);
            validateEmail(email, errors);
            if (errors.isEmpty() && !email.equalsIgnoreCase(profile.getEmail())) {
                Optional<User> other = userRepository.findByEmail(email);
                if (other.isPresent() && other.get().getId() != user.getId()) {
                    errors.add("email: This email is already used by another user.");
                } else {
                    profile.setEmail(email);
                    user.setEmail(email);
                }
            }
        }
        if (request.mobileNumber() != null) {
            String mobile = clean(request.mobileNumber());
            validateMobile(mobile, errors);
            profile.setMobileNumber(mobile);
        }
        if (request.designation() != null) {
            validateDesignation(request.designation(), errors);
            profile.setDesignation(clean(request.designation()));
        }
        if (request.joiningDate() != null) {
            validateJoiningDate(request.joiningDate(), errors);
            profile.setJoiningDate(request.joiningDate());
        }
        if (request.shiftId() != null) {
            ShiftMaster shift = resolveShift(request.shiftId(), errors);
            if (shift != null) {
                profile.setShift(shift);
            }
        }
        if (request.weeklyOff() != null) {
            profile.setWeeklyOff(String.join(",", normalizeWeeklyOff(request.weeklyOff(), errors)));
        }
        if (request.departmentId() != null && !request.departmentId().equals(profile.getDepartment().getId())) {
            DepartmentMaster department = resolveDepartment(request.departmentId(), errors);
            if (department != null) {
                profile.setDepartment(department);
                permissionsChanged = true;
                warnings.add("Department changed to " + department.getName() + ": its permission preset was applied"
                        + (hasManualChanges(profile) ? " and the manual permission changes were kept." : "."));
            }
        }
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        profile.setEditedBy(caller.email());
        if (permissionsChanged) {
            applyPermissions(profile, user);
        }
        user.setUpdatedAt(LocalDateTime.now());
        userRepository.save(user);
        profile = profileRepository.save(profile);

        sessionGuard.invalidate(user.getId());
        log.info("EMPLOYEE_UPDATE by {}: {}", caller.email(), profile.getEmployeeCode());
        return new EmployeeActionResponse(toResponse(profile, user), false, warnings);
    }

    @Transactional(rollbackFor = Exception.class)
    public EmployeeResponse changeStatus(Long id, StatusChangeRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        if (request == null || request.status() == null) {
            throw EmployeeApiException.badRequest("status is required.");
        }
        EmployeeStatus target = parseStatus(request.status());
        User user = loadUser(profile);

        profile.setStatus(target);
        switch (target) {
            case ACTIVE -> profile.setExitDate(null);
            case INACTIVE -> profile.setExitDate(request.exitDate() == null ? today() : request.exitDate());
            case SUSPENDED -> { /* exit date unchanged */ }
        }
        profile.setEditedBy(caller.email());
        user.setUpdatedAt(LocalDateTime.now());
        userRepository.save(user);
        profile = profileRepository.save(profile);

        sessionGuard.invalidate(user.getId());
        log.info("EMPLOYEE_STATUS_{} by {}: {}{}", target, caller.email(), profile.getEmployeeCode(),
                request.reason() == null ? "" : " reason=" + request.reason());
        return toResponse(profile, user);
    }

    @Transactional(rollbackFor = Exception.class)
    public EmployeeActionResponse resetPassword(Long id) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        if (profile.getStatus() != EmployeeStatus.ACTIVE) {
            throw EmployeeApiException.badRequest("Activate the employee before resetting the password.");
        }
        User user = loadUser(profile);

        String temporaryPassword = TemporaryPassword.generate();
        user.setPassword(passwordEncoder.encode(temporaryPassword));
        user.setFirstLogin(true);
        user.setPasswordLastChangedAt(LocalDateTime.now());
        user.setPasswordExpiryDate(LocalDateTime.now().plusDays(passwordExpiryDays));
        user.setUpdatedAt(LocalDateTime.now());
        userRepository.save(user);
        profile.setEditedBy(caller.email());
        profileRepository.save(profile);

        log.info("EMPLOYEE_PASSWORD_RESET by {}: {}", caller.email(), profile.getEmployeeCode());

        boolean emailRequested = notificationService.sendTemporaryPassword(profile, temporaryPassword, true);
        List<String> warnings = new ArrayList<>();
        if (!emailRequested) {
            warnings.add("The email with the new temporary password could not be sent.");
        }
        return new EmployeeActionResponse(toResponse(profile, user), emailRequested, warnings);
    }

    @Transactional(rollbackFor = Exception.class)
    public EmployeeResponse updatePermissions(Long id, PermissionOverrideRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }

        List<String> errors = new ArrayList<>();
        Set<String> extra = PermissionNames.parse(request.extraPermissions());
        Set<String> removed = PermissionNames.parse(request.removedPermissions());
        validatePermissionNames(extra, "extraPermissions", errors);
        validatePermissionNames(removed, "removedPermissions", errors);
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        User user = loadUser(profile);
        profile.setExtraPermissions(PermissionNames.join(extra));
        profile.setRemovedPermissions(PermissionNames.join(removed));
        profile.setEditedBy(caller.email());
        applyPermissions(profile, user);
        user.setUpdatedAt(LocalDateTime.now());
        userRepository.save(user);
        profile = profileRepository.save(profile);

        log.info("EMPLOYEE_PERMISSIONS by {}: {}", caller.email(), profile.getEmployeeCode());
        return toResponse(profile, user);
    }

    // =========================================================================================== shift overrides

    @Transactional(rollbackFor = Exception.class)
    public ShiftOverrideResponse addShiftOverride(Long id, ShiftOverrideRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        if (request == null || request.date() == null) {
            throw EmployeeApiException.badRequest("date is required.");
        }
        LocalDate today = today();
        if (request.date().isBefore(today)) {
            throw EmployeeApiException.badRequest("The date cannot be in the past.");
        }
        if (request.date().isAfter(today.plusDays(MAX_OVERRIDE_DAYS_AHEAD))) {
            throw EmployeeApiException.badRequest("The date cannot be more than " + MAX_OVERRIDE_DAYS_AHEAD + " days ahead.");
        }
        if (request.allowedFrom() != null && request.allowedTo() != null && request.allowedTo().isBefore(request.allowedFrom())) {
            throw EmployeeApiException.badRequest("\"Allowed to\" must not be before \"allowed from\".");
        }
        if (request.reason() != null && request.reason().length() > 255) {
            throw EmployeeApiException.badRequest("The reason is too long (255 characters at most).");
        }

        EmployeeShiftOverride o = new EmployeeShiftOverride();
        o.setEmployeeId(profile.getId());
        o.setOverrideDate(request.date());
        o.setAllowedFrom(request.allowedFrom());
        o.setAllowedTo(request.allowedTo());
        o.setReason(clean(request.reason()));
        o.setGrantedBy(caller.email());
        o = overrideRepository.save(o);

        sessionGuard.invalidate(profile.getUserId().intValue());
        log.info("EMPLOYEE_SHIFT_OVERRIDE by {}: {} date={}", caller.email(), profile.getEmployeeCode(), request.date());
        return toOverrideResponse(o);
    }

    @Transactional(readOnly = true)
    public List<ShiftOverrideResponse> listShiftOverrides(Long id) {
        callerResolver.requireManager();
        EmployeeProfile profile = find(id);
        return overrideRepository.findTop20ByEmployeeIdOrderByOverrideDateDescIdDesc(profile.getId()).stream()
                .map(this::toOverrideResponse).toList();
    }

    // =========================================================================================== helpers

    private EmployeeProfile find(Long id) {
        return profileRepository.findById(id).orElseThrow(() -> EmployeeApiException.notFound("Employee not found."));
    }

    private User loadUser(EmployeeProfile profile) {
        return userRepository.findById(profile.getUserId())
                .orElseThrow(() -> EmployeeApiException.notFound("Login account of the employee was not found."));
    }

    private String nextEmployeeCode() {
        synchronized (CODE_LOCK) {
            return CODE_PREFIX + String.format("%05d", profileRepository.highestEmployeeNumber() + 1);
        }
    }

    /** Permission entities for the names that exist; unknown names are rejected before this is called. */
    private Set<Permission> permissionsByName(Set<String> names) {
        if (names.isEmpty()) {
            return new HashSet<>();
        }
        return new HashSet<>(permissionRepository.findByNameIn(new ArrayList<>(names)));
    }

    private void applyPermissions(EmployeeProfile profile, User user) {
        Set<String> effective = PermissionNames.effective(
                PermissionNames.parse(profile.getDepartment().getDefaultPermissions()),
                PermissionNames.parse(profile.getExtraPermissions()),
                PermissionNames.parse(profile.getRemovedPermissions()));
        user.getPermissions().clear();
        user.getPermissions().addAll(permissionsByName(effective));
    }

    private boolean hasManualChanges(EmployeeProfile profile) {
        return !PermissionNames.parse(profile.getExtraPermissions()).isEmpty()
                || !PermissionNames.parse(profile.getRemovedPermissions()).isEmpty();
    }

    private Set<String> blockedNames() {
        return blockedPermissions == null ? Set.of()
                : blockedPermissions.stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    private PermissionNode toNode(Permission p, Set<String> blocked) {
        List<PermissionNode> children = p.getChildren() == null ? List.of() : p.getChildren().stream()
                .filter(c -> !blocked.contains(c.getName().trim().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(Permission::getId))
                .map(c -> toNode(c, blocked)).toList();
        return new PermissionNode(p.getName(), p.getDescription(), children);
    }

    private DepartmentMaster resolveDepartment(Long id, List<String> errors) {
        if (id == null) {
            errors.add("departmentId: Department is required.");
            return null;
        }
        DepartmentMaster department = departmentRepository.findById(id).orElse(null);
        if (department == null) {
            errors.add("departmentId: Department was not found.");
            return null;
        }
        if (!department.isActive() || !department.getScopes().contains(DepartmentScopeType.EMPLOYEE)) {
            errors.add("departmentId: This department cannot be used for employees.");
            return null;
        }
        return department;
    }

    private ShiftMaster resolveShift(Long id, List<String> errors) {
        if (id == null) {
            errors.add("shiftId: Shift is required.");
            return null;
        }
        ShiftMaster shift = shiftRepository.findById(id).orElse(null);
        if (shift == null) {
            errors.add("shiftId: Shift was not found.");
            return null;
        }
        if (!shift.isActive()) {
            errors.add("shiftId: This shift is not active.");
            return null;
        }
        return shift;
    }

    private void validateName(String name, List<String> errors) {
        if (name == null || !NAME.matcher(name).matches()) {
            errors.add("name: Enter the full name (2-100 letters; spaces, dots, apostrophes and hyphens are allowed).");
        }
    }

    private void validateEmail(String email, List<String> errors) {
        if (email == null || email.length() > 150 || !EMAIL.matcher(email).matches()) {
            errors.add("email: Enter a valid official email address.");
        }
    }

    private void validateMobile(String mobile, List<String> errors) {
        if (mobile != null && !MOBILE.matcher(mobile).matches()) {
            errors.add("mobileNumber: Mobile number must be 10 digits.");
        }
    }

    private void validateDesignation(String designation, List<String> errors) {
        if (designation != null && designation.trim().length() > 100) {
            errors.add("designation: Designation is too long (100 characters at most).");
        }
    }

    private void validateJoiningDate(LocalDate date, List<String> errors) {
        if (date.isAfter(today().plusDays(90))) {
            errors.add("joiningDate: Joining date cannot be more than 90 days ahead.");
        }
        if (date.isBefore(LocalDate.of(2000, 1, 1))) {
            errors.add("joiningDate: Joining date is not valid.");
        }
    }

    private List<String> normalizeWeeklyOff(List<String> requested, List<String> errors) {
        if (requested == null) {
            return List.of(DayOfWeek.SUNDAY.name());
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String raw : requested) {
            try {
                days.add(DayOfWeek.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
            } catch (Exception e) {
                errors.add("weeklyOff: \"" + raw + "\" is not a day of the week.");
            }
        }
        if (days.size() == 7) {
            errors.add("weeklyOff: Every day cannot be a weekly off.");
        }
        return days.stream().sorted().map(Enum::name).toList();
    }

    private void validatePermissionNames(Set<String> names, String field, List<String> errors) {
        if (names.isEmpty()) {
            return;
        }
        Set<String> blocked = blockedNames();
        for (String n : names) {
            if (blocked.contains(n.toLowerCase(Locale.ROOT))) {
                errors.add(field + ": \"" + n + "\" cannot be given to an employee.");
                return;
            }
        }
        Set<String> found = permissionRepository.findByNameIn(new ArrayList<>(names)).stream()
                .map(Permission::getName).collect(Collectors.toSet());
        List<String> unknown = names.stream().filter(n -> !found.contains(n)).toList();
        if (!unknown.isEmpty()) {
            errors.add(field + ": unknown permission(s): " + String.join(", ", unknown) + ".");
        }
    }

    private EmployeeStatus parseStatus(String status) {
        try {
            return EmployeeStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw EmployeeApiException.badRequest("status must be ACTIVE, INACTIVE or SUSPENDED.");
        }
    }

    private LocalDate today() {
        return LocalDate.now(ZoneId.of(timezone));
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    // =========================================================================================== mapping

    private EmployeeResponse toResponse(EmployeeProfile p, User user) {
        ShiftMaster s = p.getShift();
        DepartmentMaster d = p.getDepartment();
        Set<String> preset = PermissionNames.parse(d.getDefaultPermissions());
        Set<String> extra = PermissionNames.parse(p.getExtraPermissions());
        Set<String> removed = PermissionNames.parse(p.getRemovedPermissions());
        Set<String> effective = PermissionNames.effective(preset, extra, removed);
        List<String> weeklyOff = ShiftRules.parseWeeklyOff(p.getWeeklyOff()).stream().sorted().map(Enum::name).toList();
        return new EmployeeResponse(p.getId(), p.getUserId(), p.getEmployeeCode(), p.getFullName(), p.getEmail(),
                p.getMobileNumber(), d.getId(), d.getCode(), d.getName(), p.getDesignation(), p.getJoiningDate(),
                p.getExitDate(), s.getId(), s.getName(),
                ShiftRules.label(s.getName(), s.isAlwaysOpen(), s.getStartTime(), s.getEndTime()),
                weeklyOff, p.getStatus().name(), sorted(effective), sorted(preset), sorted(extra), sorted(removed),
                user == null ? null : user.isFirstLogin(),
                p.getCreatedOn(), p.getCreatedBy(), p.getLastEditedOn(), p.getEditedBy());
    }

    private static List<String> sorted(Collection<String> names) {
        return new TreeSet<>(names).stream().toList();
    }

    private ShiftOverrideResponse toOverrideResponse(EmployeeShiftOverride o) {
        return new ShiftOverrideResponse(o.getId(), o.getOverrideDate(), o.getAllowedFrom(), o.getAllowedTo(),
                o.getReason(), o.getGrantedBy(), o.getCreatedOn());
    }
}
