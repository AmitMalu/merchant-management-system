package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Employee.DepartmentMaster;
import com.project2.ism.Model.Employee.DepartmentScopeType;
import com.project2.ism.Model.Employee.ShiftMaster;
import com.project2.ism.Repository.DepartmentMasterRepository;
import com.project2.ism.Repository.PermissionRepository;
import com.project2.ism.Repository.ShiftMasterRepository;
import com.project2.ism.Service.AdminServices.PermissionService;
import com.project2.ism.util.PermissionNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/**
 * Starting departments and shifts for Employee Management, and the "Employee Management" permission itself.
 *
 * Departments and shifts are only added when their table is empty, so anything a SuperAdmin changes or adds later
 * is never overwritten. The permission presets are permission names the admin sidebar uses; a name that does not
 * exist yet is left out. They are a starting point and can be changed on the Departments screen.
 */
@Component
public class EmployeeMasterDataInitializer {

    private static final Logger log = LoggerFactory.getLogger(EmployeeMasterDataInitializer.class);

    private final DepartmentMasterRepository departmentRepository;
    private final ShiftMasterRepository shiftRepository;
    private final PermissionRepository permissionRepository;
    private final PermissionService permissionService;

    @Autowired
    public EmployeeMasterDataInitializer(DepartmentMasterRepository departmentRepository,
                                         ShiftMasterRepository shiftRepository,
                                         PermissionRepository permissionRepository,
                                         PermissionService permissionService) {
        this.departmentRepository = departmentRepository;
        this.shiftRepository = shiftRepository;
        this.permissionRepository = permissionRepository;
        this.permissionService = permissionService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        try {
            // adds only the permissions that do not exist yet (including "Employee Management"); never changes existing ones
            permissionService.addMissingDefaultPermissions();

            if (departmentRepository.count() == 0) {
                department("OPS", "Operations", "Ops & Support",
                        List.of("My Permissions", "Customer List", "Support Tickets", "Reports", "Transaction Monitoring"),
                        Set.of(DepartmentScopeType.EMPLOYEE));
                department("ACCOUNTS", "Accounts", "Finance & Payouts",
                        List.of("My Permissions", "Prefund Authorization", "Batch Status", "Reports"),
                        Set.of(DepartmentScopeType.EMPLOYEE, DepartmentScopeType.INVOICE));
                department("KYC", "KYC", "Verification & Onboarding",
                        List.of("My Permissions", "Customer List", "Onboard Customer", "Merchant Approval", "Support Tickets"),
                        Set.of(DepartmentScopeType.EMPLOYEE));
                department("SALES", "Sales", "Growth & Business",
                        List.of("My Permissions", "Customer List", "Onboard Customer", "Pricing Scheme", "Product Scheme Assign", "Reports"),
                        Set.of(DepartmentScopeType.EMPLOYEE));
                log.info("Employee departments seeded");
            }
            if (shiftRepository.count() == 0) {
                shift("MORNING", "Morning", LocalTime.of(9, 0), LocalTime.of(18, 0), false);
                shift("EVENING", "Evening", LocalTime.of(14, 0), LocalTime.of(23, 0), false);
                shift("NIGHT", "Night", LocalTime.of(22, 0), LocalTime.of(6, 0), false);
                shift("FULL24", "24x7", null, null, true);
                log.info("Employee shifts seeded");
            }
        } catch (Exception e) {
            // never stop the application because of the starting data
            log.error("Could not seed the Employee Management starting data: {}", e.getMessage(), e);
        }
    }

    private void department(String code, String name, String description, List<String> permissionNames,
                            Set<DepartmentScopeType> scopes) {
        // keep only the names that exist in the permissions table
        List<String> existing = permissionRepository.findByNameIn(permissionNames).stream()
                .map(p -> p.getName()).toList();
        DepartmentMaster d = new DepartmentMaster();
        d.setCode(code);
        d.setName(name);
        d.setDescription(description);
        d.setDefaultPermissions(existing.isEmpty() ? null : PermissionNames.join(existing));
        d.getScopes().addAll(scopes);
        d.setCreatedBy("SYSTEM");
        departmentRepository.save(d);
    }

    private void shift(String code, String name, LocalTime start, LocalTime end, boolean alwaysOpen) {
        ShiftMaster s = new ShiftMaster();
        s.setCode(code);
        s.setName(name);
        s.setStartTime(start);
        s.setEndTime(end);
        s.setAlwaysOpen(alwaysOpen);
        s.setCreatedBy("SYSTEM");
        shiftRepository.save(s);
    }
}
