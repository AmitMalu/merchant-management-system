package com.project2.ism.Controller.EmployeeControllers;

import com.project2.ism.DTO.Employee.EmployeeDtos.ShiftRequest;
import com.project2.ism.DTO.Employee.EmployeeDtos.ShiftResponse;
import com.project2.ism.Service.Employee.ShiftService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Shifts. Reading is for employee managers; creating and changing is SuperAdmin only. */
@RestController
@RequestMapping("/admin/shifts")
public class ShiftController {

    private final ShiftService shiftService;

    @Autowired
    public ShiftController(ShiftService shiftService) {
        this.shiftService = shiftService;
    }

    @GetMapping
    public List<ShiftResponse> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return shiftService.list(includeInactive);
    }

    @PostMapping
    public ResponseEntity<ShiftResponse> create(@RequestBody ShiftRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(shiftService.create(request));
    }

    @PutMapping("/{id}")
    public ShiftResponse update(@PathVariable Long id, @RequestBody ShiftRequest request) {
        return shiftService.update(id, request);
    }
}
