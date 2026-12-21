package com.project2.ism.Controller.ChargebackControllers;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Model.Chargeback.ChargebackPriority;
import com.project2.ism.Model.Chargeback.ChargebackReason;
import com.project2.ism.Model.Chargeback.ChargebackStatus;
import com.project2.ism.Service.Chargeback.ChargebackCallerResolver;
import com.project2.ism.Service.Chargeback.ChargebackCallerResolver.Caller;
import com.project2.ism.Service.Chargeback.ChargebackQueryService;
import com.project2.ism.Service.Chargeback.ChargebackQueryService.FileDownload;
import com.project2.ism.Service.Chargeback.ChargebackService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Chargeback cases for the admin side. The caller and the permission are checked on the server in every method
 * (ChargebackCallerResolver); the URL rule in SecurityConfig only keeps non-admins out.
 *
 * Commands return the refreshed case, so the screen can redraw without another call.
 */
@RestController
@RequestMapping("/admin/chargebacks")
public class AdminChargebackController {

    private final ChargebackCallerResolver callers;
    private final ChargebackService service;
    private final ChargebackQueryService query;

    public AdminChargebackController(ChargebackCallerResolver callers, ChargebackService service, ChargebackQueryService query) {
        this.callers = callers;
        this.service = service;
        this.query = query;
    }

    // ---------------------------------------------------------------- reading

    @GetMapping("/summary")
    public DashboardSummary summary() {
        callers.requireHandler();
        return query.summary();
    }

    @GetMapping
    public PageResult<CaseRow> list(@RequestParam(required = false) String tab,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(required = false) ChargebackStatus status,
                                    @RequestParam(required = false) ChargebackPriority priority,
                                    @RequestParam(required = false) ChargebackReason reason,
                                    @RequestParam(required = false) Long merchantId,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        callers.requireHandler();
        return query.list(tab, q, status, priority, reason, merchantId, page, size);
    }

    @GetMapping("/search-transactions")
    public List<TransactionRow> searchTransactions(@RequestParam String q) {
        callers.requireHandler();
        return query.searchTransactions(q);
    }

    @GetMapping("/{id}")
    public CaseDetail detail(@PathVariable Long id) {
        callers.requireHandler();
        return query.detail(id, callers.canApprove());
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    public ResponseEntity<org.springframework.core.io.Resource> download(@PathVariable Long id, @PathVariable Long attachmentId) {
        callers.requireHandler();
        return asDownload(query.download(id, attachmentId));
    }

    // ---------------------------------------------------------------- handling a case

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CaseDetail open(@RequestPart("data") OpenCaseRequest data,
                           @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Caller caller = callers.requireHandler();
        Long id = service.openCase(caller, data, files);
        return query.detail(id, callers.canApprove());
    }

    @PostMapping(value = "/{id}/request-details", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CaseDetail requestDetails(@PathVariable Long id, @RequestPart("data") MessageRequest data,
                                     @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Caller caller = callers.requireHandler();
        service.requestDetails(caller, id, data, files);
        return query.detail(id, callers.canApprove());
    }

    @PostMapping(value = "/{id}/notes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CaseDetail addNote(@PathVariable Long id, @RequestPart("data") MessageRequest data,
                              @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Caller caller = callers.requireHandler();
        service.addNote(caller, id, data, files);
        return query.detail(id, callers.canApprove());
    }

    @PostMapping(value = "/{id}/bank-reply", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CaseDetail bankReply(@PathVariable Long id, @RequestPart("data") MessageRequest data,
                                @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Caller caller = callers.requireHandler();
        service.recordBankReply(caller, id, data, files);
        return query.detail(id, callers.canApprove());
    }

    @PostMapping(value = "/{id}/send-to-bank", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CaseDetail sendToBank(@PathVariable Long id, @RequestPart("data") SendToBankRequest data,
                                 @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Caller caller = callers.requireHandler();
        service.sendToBank(caller, id, data, files);
        return query.detail(id, callers.canApprove());
    }

    @PutMapping("/{id}")
    public CaseDetail update(@PathVariable Long id, @RequestBody UpdateCaseRequest data) {
        Caller caller = callers.requireHandler();
        service.updateCase(caller, id, data);
        return query.detail(id, callers.canApprove());
    }

    @PutMapping("/{id}/assignee")
    public CaseDetail assign(@PathVariable Long id, @RequestBody AssignRequest data) {
        Caller caller = callers.requireHandler();
        service.assign(caller, id, data == null ? null : data.userId());
        return query.detail(id, callers.canApprove());
    }

    @PostMapping("/{id}/close")
    public CaseDetail close(@PathVariable Long id) {
        Caller caller = callers.requireHandler();
        service.close(caller, id);
        return query.detail(id, callers.canApprove());
    }

    // ---------------------------------------------------------------- the money decisions (approver only)

    @PostMapping("/{id}/resolve")
    public CaseDetail resolve(@PathVariable Long id, @RequestBody ResolveRequest data) {
        Caller approver = callers.requireApprover();
        service.resolve(approver, id, data);
        return query.detail(id, true);
    }

    @PostMapping("/{id}/cancel")
    public CaseDetail cancel(@PathVariable Long id, @RequestBody CancelRequest data) {
        Caller approver = callers.requireApprover();
        service.cancel(approver, id, data);
        return query.detail(id, true);
    }

    // ----------------------------------------------------------------

    static ResponseEntity<org.springframework.core.io.Resource> asDownload(FileDownload f) {
        MediaType type;
        try {
            type = MediaType.parseMediaType(f.contentType());
        } catch (Exception e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }
}
