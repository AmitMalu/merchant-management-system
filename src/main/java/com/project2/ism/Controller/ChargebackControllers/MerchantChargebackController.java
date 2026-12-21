package com.project2.ism.Controller.ChargebackControllers;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Service.CallerIdentityService;
import com.project2.ism.Service.Chargeback.ChargebackQueryService;
import com.project2.ism.Service.Chargeback.ChargebackService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Chargeback cases for the logged-in merchant. A merchant can only see and reply to its own cases; it cannot raise one.
 * The merchant id comes from the login (CallerIdentityService), never from the request.
 */
@RestController
@RequestMapping("/chargebacks/my")
public class MerchantChargebackController {

    private final CallerIdentityService identity;
    private final ChargebackService service;
    private final ChargebackQueryService query;

    public MerchantChargebackController(CallerIdentityService identity, ChargebackService service, ChargebackQueryService query) {
        this.identity = identity;
        this.service = service;
        this.query = query;
    }

    @GetMapping("/summary")
    public MerchantSummary summary() {
        return query.merchantSummary(identity.currentMerchantId());
    }

    @GetMapping
    public PageResult<CaseRow> list(@RequestParam(required = false) String tab,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return query.merchantList(identity.currentMerchantId(), tab, page, size);
    }

    @GetMapping("/{id}")
    public MerchantCaseDetail detail(@PathVariable Long id) {
        return query.merchantDetail(identity.currentMerchantId(), id);
    }

    @PostMapping("/{id}/seen")
    public ResponseEntity<Void> seen(@PathVariable Long id) {
        service.merchantSeen(identity.currentMerchantId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/{id}/reply", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MerchantCaseDetail reply(@PathVariable Long id, @RequestPart("data") MessageRequest data,
                                    @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        Long merchantId = identity.currentMerchantId();
        service.merchantReply(merchantId, id, data, files);
        return query.merchantDetail(merchantId, id);
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    public ResponseEntity<org.springframework.core.io.Resource> download(@PathVariable Long id, @PathVariable Long attachmentId) {
        return AdminChargebackController.asDownload(query.merchantDownload(identity.currentMerchantId(), id, attachmentId));
    }
}
