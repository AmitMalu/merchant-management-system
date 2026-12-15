package com.project2.ism.Service.Employee;

import com.project2.ism.DTO.Employee.EmployeeDtos.ShiftRequest;
import com.project2.ism.DTO.Employee.EmployeeDtos.ShiftResponse;
import com.project2.ism.Exception.EmployeeApiException;
import com.project2.ism.Model.Employee.ShiftMaster;
import com.project2.ism.Repository.ShiftMasterRepository;
import com.project2.ism.util.ShiftRules;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class ShiftService {

    private static final Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,19}$");

    private final ShiftMasterRepository shiftRepository;
    private final EmployeeCallerResolver callerResolver;

    @Autowired
    public ShiftService(ShiftMasterRepository shiftRepository, EmployeeCallerResolver callerResolver) {
        this.shiftRepository = shiftRepository;
        this.callerResolver = callerResolver;
    }

    /** includeInactive (SuperAdmin only) also returns switched-off shifts. */
    @Transactional(readOnly = true)
    public List<ShiftResponse> list(boolean includeInactive) {
        if (includeInactive) {
            callerResolver.requireSuperAdmin();
        } else {
            callerResolver.requireManager();
        }
        List<ShiftMaster> shifts = includeInactive
                ? shiftRepository.findAllByOrderByNameAsc()
                : shiftRepository.findByActiveTrueOrderByNameAsc();
        return shifts.stream().map(this::toResponse).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public ShiftResponse create(ShiftRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireSuperAdmin();
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }

        List<String> errors = new ArrayList<>();
        String code = request.code() == null ? null : request.code().trim().toUpperCase(Locale.ROOT);
        if (code == null || !CODE.matcher(code).matches()) {
            errors.add("code: Code must be 2-20 characters: capital letters, digits or underscore, starting with a letter.");
        } else if (shiftRepository.existsByCode(code)) {
            errors.add("code: This code is already used.");
        }
        validateCommon(request, errors);
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        ShiftMaster s = new ShiftMaster();
        s.setCode(code);
        apply(s, request);
        s.setCreatedBy(caller.email());
        return toResponse(shiftRepository.save(s));
    }

    @Transactional(rollbackFor = Exception.class)
    public ShiftResponse update(Long id, ShiftRequest request) {
        EmployeeCallerResolver.Caller caller = callerResolver.requireSuperAdmin();
        if (request == null) {
            throw EmployeeApiException.badRequest("Request body is required.");
        }
        ShiftMaster s = shiftRepository.findById(id).orElseThrow(() -> EmployeeApiException.notFound("Shift not found."));

        List<String> errors = new ArrayList<>();
        if (request.code() != null && !request.code().trim().equalsIgnoreCase(s.getCode())) {
            errors.add("code: The code cannot be changed.");
        }
        validateCommon(request, errors);
        if (!errors.isEmpty()) {
            throw EmployeeApiException.validation(errors);
        }

        apply(s, request);
        s.setEditedBy(caller.email());
        return toResponse(shiftRepository.save(s));
    }

    private void validateCommon(ShiftRequest request, List<String> errors) {
        if (request.name() == null || request.name().trim().length() < 2 || request.name().trim().length() > 100) {
            errors.add("name: Name must be 2-100 characters.");
        }
        if (!Boolean.TRUE.equals(request.alwaysOpen())) {
            if (request.startTime() == null || request.endTime() == null) {
                errors.add("startTime: Start and end time are required (or choose 24x7).");
            } else if (request.startTime().equals(request.endTime())) {
                errors.add("endTime: End time must be different from the start time.");
            }
        }
    }

    private void apply(ShiftMaster s, ShiftRequest request) {
        s.setName(request.name().trim());
        boolean alwaysOpen = Boolean.TRUE.equals(request.alwaysOpen());
        s.setAlwaysOpen(alwaysOpen);
        s.setStartTime(alwaysOpen ? null : request.startTime());
        s.setEndTime(alwaysOpen ? null : request.endTime());
        if (request.active() != null) {
            s.setActive(request.active());
        }
    }

    private ShiftResponse toResponse(ShiftMaster s) {
        return new ShiftResponse(s.getId(), s.getCode(), s.getName(), s.getStartTime(), s.getEndTime(),
                s.isAlwaysOpen(), s.isActive(),
                ShiftRules.label(s.getName(), s.isAlwaysOpen(), s.getStartTime(), s.getEndTime()));
    }
}
