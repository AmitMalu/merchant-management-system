package com.project2.ism.Controller.EmployeeControllers;

import com.project2.ism.DTO.Employee.EmployeeDtos.DepartmentRequest;
import com.project2.ism.DTO.Employee.EmployeeDtos.DepartmentResponse;
import com.project2.ism.Service.Employee.DepartmentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Departments. Reading is for employee managers (scope=EMPLOYEE, CHARGEBACK or INVOICE); changing is SuperAdmin only. */
@RestController
@RequestMapping("/admin/departments")
public class DepartmentController {

    private final DepartmentService departmentService;

    @Autowired
    public DepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    @GetMapping
    public List<DepartmentResponse> list(@RequestParam(required = false) String scope,
                                         @RequestParam(defaultValue = "false") boolean includeInactive) {
        return departmentService.list(scope, includeInactive);
    }

    @PostMapping
    public ResponseEntity<DepartmentResponse> create(@RequestBody DepartmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(departmentService.create(request));
    }

    @PutMapping("/{id}")
    public DepartmentResponse update(@PathVariable Long id, @RequestBody DepartmentRequest request) {
        return departmentService.update(id, request);
    }
}
