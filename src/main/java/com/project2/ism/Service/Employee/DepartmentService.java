package com.project2.ism.Service.Employee;

import com.project2.ism.DTO.Employee.EmployeeDtos.DepartmentRequest;
import com.project2.ism.DTO.Employee.EmployeeDtos.DepartmentResponse;
import com.project2.ism.Exception.EmployeeApiException;
import com.project2.ism.Model.Employee.DepartmentMaster;
import com.project2.ism.Model.Employee.DepartmentScopeType;
import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.DepartmentMasterRepository;
import com.project2.ism.Repository.EmployeeProfileRepository;
import com.project2.ism.Repository.PermissionRepository;
import com.project2.ism.Repository.UserRepository;
import com.project2.ism.util.PermissionNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class DepartmentService {

    private static final Logger log = LoggerFactory.getLogger(DepartmentService.class);
    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,19}$");

    private final DepartmentMasterRepository departmentRepository;
    private final EmployeeProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final PermissionRepository permissionRepository;
    private final EmployeeCallerResolver callerResolver;
    private final EmployeeSessionGuard sessionGuard;

    @Value("${employee.blocked-permissions:Employee Management,Admin Management}")
    private List<String> blockedPermissions;

    @Autowired
    public DepartmentService(DepartmentMasterRepository departmentRepository,
                             EmployeeProfileRepository profileRepository,
                             UserRepository userRepository,
                             PermissionRepository permissionRepository,
                             EmployeeCallerResolver callerResolver,
                             EmployeeSessionGuard sessionGuard) {
        this.departmentRepository = departmentRepository;
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.permissionRepository = permissionRepository;
        this.callerResolver = callerResolver;
        this.sessionGuard = sessionGuard;
    }

    /**
     * Departments for a dropdown. scope (EMPLOYEE, CHARGEBACK, INVOICE) limits the list to departments with that tag;
     * includeInactive (SuperAdmin only) also returns switched-off ones.
     */
    @Transactional(readOnly = true)
    public List<DepartmentResponse> list(String scope, boolean includeInactive) {
        if (includeInactive) {
            callerResolver.requireSuperAdmin();
        } else {
            callerResolver.requireManager();
        }

        List<DepartmentMaster> departments = departmentRepository.findAllByOrderByNameAsc();
        if (scope != null && !scope.isBlank()) {
            DepartmentScopeType type = parseScope(scope);
            departments = departments.stream().filter(d -> d.getScopes().contains(type)).toList();
        }
        if (!includeInactive) {
            departments = departments.stream().filter(DepartmentMaster::isActive).toList();
        }

        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : profileRepository.countByDepartment()) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return departments.stream().map(d -> toResponse(d, counts.getOrDefault(d.getId(), 0L))).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public DepartmentResponse create(DepartmentRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireSuperAdmin();
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }

        List<String> errors = new ArrayList<>();
        String code = request.code() == null ? null : request.code().trim().toUpperCase(Locale.ROOT);
        if (code == null || !CODE.matcher(code).matches()) {
            errors.add("code: Code must be 2-20 characters: capital letters, digits or underscore, starting with a letter.");
        } else if (departmentRepository.existsByCode(code)) {
            errors.add("code: This code is already used.");
        }
        Set<DepartmentScopeType> scopes = parseScopes(request.scopes(), errors);
        validateCommon(request, errors);
        String permissions = validatePermissions(request.defaultPermissions(), errors);
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        DepartmentMaster d = new DepartmentMaster();
        d.setCode(code);
        d.setName(request.name().trim());
        d.setDescription(blankToNull(request.description()));
        d.setDefaultPermissions(permissions);
        d.setScopes(scopes);
        d.setActive(request.active() == null || request.active());
        d.setCreatedBy(caller.email());
        return toResponse(departmentRepository.save(d), 0);
    }

    @Transactional(rollbackFor = Exception.class)
    public DepartmentResponse update(Long id, DepartmentRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireSuperAdmin();
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }
        DepartmentMaster d = departmentRepository.findById(id)
                .orElseThrow(() -> EmployeeApiException.notFound("Department not found."));

        List<String> errors = new ArrayList<>();
        if (request.code() != null && !request.code().trim().equalsIgnoreCase(d.getCode())) {
            errors.add("code: The code cannot be changed.");
        }
        Set<DepartmentScopeType> scopes = parseScopes(request.scopes(), errors);
        validateCommon(request, errors);
        String permissions = validatePermissions(request.defaultPermissions(), errors);
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        String oldPreset = d.getDefaultPermissions() == null ? "" : d.getDefaultPermissions();
        d.setName(request.name().trim());
        d.setDescription(blankToNull(request.description()));
        d.setDefaultPermissions(permissions);
        d.setScopes(scopes);
        if (request.active() != null) {
            d.setActive(request.active());
        }
        d.setEditedBy(caller.email());
        d = departmentRepository.save(d);

        long updated = 0;
        if (Boolean.TRUE.equals(request.applyToEmployees()) && !oldPreset.equals(permissions == null ? "" : permissions)) {
            updated = pushPresetToEmployees(d);
        }
        log.info("Department {} updated by {}; preset pushed to {} employee(s)", d.getCode(), caller.email(), updated);
        return toResponse(d, profileRepository.findByDepartment_Id(d.getId()).size());
    }

    /** Re-applies the department preset (plus each employee's own extra/removed permissions) to every employee in it. */
    private long pushPresetToEmployees(DepartmentMaster department) {
        long count = 0;
        for (EmployeeProfile profile : profileRepository.findByDepartment_Id(department.getId())) {
            User user = userRepository.findById(profile.getUserId()).orElse(null);
            if (user == null) {
                continue;
            }
            Set<String> effective = PermissionNames.effective(
                    PermissionNames.parse(department.getDefaultPermissions()),
                    PermissionNames.parse(profile.getExtraPermissions()),
                    PermissionNames.parse(profile.getRemovedPermissions()));
            user.getPermissions().clear();
            if (!effective.isEmpty()) {
                user.getPermissions().addAll(permissionRepository.findByNameIn(new ArrayList<>(effective)));
            }
            user.setUpdatedAt(LocalDateTime.now());
            userRepository.save(user);
            sessionGuard.invalidate(user.getId());
            count++;
        }
        return count;
    }

    // ------------------------------------------------------------------------------------ validation

    private void validateCommon(DepartmentRequest request, List<String> errors) {
        if (request.name() == null || request.name().trim().length() < 2 || request.name().trim().length() > 100) {
            errors.add("name: Name must be 2-100 characters.");
        }
        if (request.description() != null && request.description().length() > 255) {
            errors.add("description: Description is too long (255 characters at most).");
        }
    }

    /** Returns the joined, sorted permission string (null when empty). */
    private String validatePermissions(List<String> requested, List<String> errors) {
        Set<String> names = PermissionNames.parse(requested);
        if (names.isEmpty()) {
            return null;
        }
        Set<String> blocked = blockedPermissions == null ? Set.of()
                : blockedPermissions.stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        for (String n : names) {
            if (blocked.contains(n.toLowerCase(Locale.ROOT))) {
                errors.add("defaultPermissions: \"" + n + "\" cannot be given to employees.");
                return null;
            }
        }
        Set<String> found = permissionRepository.findByNameIn(new ArrayList<>(names)).stream()
                .map(Permission::getName).collect(Collectors.toSet());
        List<String> unknown = names.stream().filter(n -> !found.contains(n)).toList();
        if (!unknown.isEmpty()) {
            errors.add("defaultPermissions: unknown permission(s): " + String.join(", ", unknown) + ".");
            return null;
        }
        return PermissionNames.join(names);
    }

    private Set<DepartmentScopeType> parseScopes(List<String> raw, List<String> errors) {
        Set<DepartmentScopeType> scopes = new LinkedHashSet<>();
        boolean bad = false;
        if (raw != null) {
            for (String s : raw) {
                try {
                    scopes.add(parseScope(s));
                } catch (EmployeeApiException e) {
                    errors.add("scopes: " + e.getMessage());
                    bad = true;
                }
            }
        }
        if (scopes.isEmpty() && !bad) {
            errors.add("scopes: Choose at least one place where this department is used.");
        }
        return scopes;
    }

    private DepartmentScopeType parseScope(String scope) {
        try {
            return DepartmentScopeType.valueOf(scope.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw EmployeeApiException.badRequest("\"" + scope + "\" is not a valid scope. Use EMPLOYEE, CHARGEBACK or INVOICE.");
        }
    }

    private DepartmentResponse toResponse(DepartmentMaster d, long employeeCount) {
        return new DepartmentResponse(d.getId(), d.getCode(), d.getName(), d.getDescription(),
                new TreeSet<>(PermissionNames.parse(d.getDefaultPermissions())).stream().toList(),
                d.getScopes().stream().map(Enum::name).sorted().toList(), d.isActive(), employeeCount);
    }

    private static String blankToNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }
}
