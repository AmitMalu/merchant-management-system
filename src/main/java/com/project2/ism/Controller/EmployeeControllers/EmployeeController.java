package com.project2.ism.Controller.EmployeeControllers;

import com.project2.ism.DTO.Employee.EmployeeDtos.*;
import com.project2.ism.Service.Employee.EmployeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Employee Management. The SuperAdmin, or an Admin with the "Employee Management" permission (checked in the
 * service from the signed login token). Errors become the right HTTP status in EmployeeExceptionHandler.
 */
@RestController
@RequestMapping("/admin/employees")
public class EmployeeController {

    private final EmployeeService employeeService;

    @Autowired
    public EmployeeController(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    @PostMapping
    public ResponseEntity<EmployeeActionResponse> create(@RequestBody CreateEmployeeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(employeeService.create(request));
    }

    @GetMapping
    public EmployeePage list(@RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "10") int size,
                             @RequestParam(required = false) String search,
                             @RequestParam(required = false) Long departmentId,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) Long shiftId) {
        return employeeService.list(page, size, search, departmentId, status, shiftId);
    }

    @GetMapping("/summary")
    public EmployeeSummary summary() {
        return employeeService.summary();
    }

    @GetMapping("/permission-tree")
    public List<PermissionNode> permissionTree() {
        return employeeService.permissionTree();
    }

    @GetMapping("/{id}")
    public EmployeeResponse get(@PathVariable Long id) {
        return employeeService.get(id);
    }

    @PutMapping("/{id}")
    public EmployeeActionResponse update(@PathVariable Long id, @RequestBody UpdateEmployeeRequest request) {
        return employeeService.update(id, request);
    }

    @PatchMapping("/{id}/status")
    public EmployeeResponse changeStatus(@PathVariable Long id, @RequestBody StatusChangeRequest request) {
        return employeeService.changeStatus(id, request);
    }

    @PostMapping("/{id}/reset-password")
    public EmployeeActionResponse resetPassword(@PathVariable Long id) {
        return employeeService.resetPassword(id);
    }

    @PutMapping("/{id}/permissions")
    public EmployeeResponse updatePermissions(@PathVariable Long id, @RequestBody PermissionOverrideRequest request) {
        return employeeService.updatePermissions(id, request);
    }

    @GetMapping("/{id}/shift-overrides")
    public List<ShiftOverrideResponse> shiftOverrides(@PathVariable Long id) {
        return employeeService.listShiftOverrides(id);
    }

    @PostMapping("/{id}/shift-overrides")
    public ResponseEntity<ShiftOverrideResponse> addShiftOverride(@PathVariable Long id, @RequestBody ShiftOverrideRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(employeeService.addShiftOverride(id, request));
    }
}
