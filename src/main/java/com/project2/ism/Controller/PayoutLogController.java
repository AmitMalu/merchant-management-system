package com.project2.ism.Controller;

import com.project2.ism.DTO.PayoutDTO.PayoutLogDto;
import com.project2.ism.Service.PayoutLogService;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/** Payout vendor calls, for the Logs screen. Under /admin-logs, so admins only (SecurityConfig). */
@RestController
@RequestMapping("/admin-logs/payout")
public class PayoutLogController {

    private final PayoutLogService service;

    public PayoutLogController(PayoutLogService service) {
        this.service = service;
    }

    @GetMapping
    public Page<PayoutLogDto> search(
            @RequestParam(required = false) String vendor,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "false") boolean errors,
            @RequestParam(required = false) String reference,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        return service.search(vendor, type, errors, reference, start, end, page, size);
    }
}
