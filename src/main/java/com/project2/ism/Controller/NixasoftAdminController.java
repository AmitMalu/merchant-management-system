package com.project2.ism.Controller;

import com.project2.ism.DTO.ReportDTO.ApiResponse;
import com.project2.ism.Service.Nixasoft.NixasoftAdminService;
import com.project2.ism.Service.Nixasoft.NixasoftPayoutStatusService;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/** Admin / super admin only: the /payment-routing/** rule in SecurityConfig covers this path. */
@RestController
@RequestMapping("/payment-routing/nixasoft")
public class NixasoftAdminController {

    private final NixasoftAdminService service;
    private final NixasoftPayoutStatusService statusService;

    public NixasoftAdminController(NixasoftAdminService service, NixasoftPayoutStatusService statusService) {
        this.service = service;
        this.statusService = statusService;
    }

    private static <T> ResponseEntity<ApiResponse<T>> ok(String message, T data) {
        return ResponseEntity.ok(new ApiResponse<>(true, message, data, null, LocalDateTime.now()));
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<NixasoftAdminService.Overview>> overview() {
        return ok("Nixasoft overview fetched", service.overview());
    }

    /** Asks Nixasoft, so it is its own call: the rest of the screen does not wait for it. */
    @GetMapping("/balance")
    public ResponseEntity<ApiResponse<NixasoftAdminService.Balance>> balance() {
        return ok("Nixasoft balance", service.balance());
    }

    @GetMapping("/beneficiaries")
    public ResponseEntity<ApiResponse<Page<NixasoftAdminService.Row>>> beneficiaries(
            @RequestParam(defaultValue = "ALL") String filter,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return ok("Beneficiaries fetched", service.list(filter, page, size));
    }

    @GetMapping("/payouts")
    public ResponseEntity<ApiResponse<Page<NixasoftAdminService.PendingPayout>>> pendingPayouts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ok("Pending payouts fetched", service.pendingPayouts(page, size));
    }

    /** Asks Nixasoft about one pending payout now. A final answer settles it, the same as the automatic check. */
    @PostMapping("/payouts/{id}/check")
    public ResponseEntity<ApiResponse<Void>> checkPayout(@PathVariable Long id) {
        try {
            return ok(statusService.checkNow(id), null);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest()
                    .body(new ApiResponse<>(false, e.getMessage(), null, null, LocalDateTime.now()));
        }
    }

    @PostMapping("/beneficiaries/{id}/check")
    public ResponseEntity<ApiResponse<Void>> check(@PathVariable Long id) {
        try {
            return ok(service.checkAgain(id), null);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(new ApiResponse<>(false, e.getMessage(), null, null, LocalDateTime.now()));
        }
    }
}
