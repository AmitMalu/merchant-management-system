package com.project2.ism.Controller.InvoiceControllers;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Service.Invoice.InvoiceCallerResolver;
import com.project2.ism.Service.Invoice.TaxSummaryService;
import com.project2.ism.Service.Invoice.TdsService;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

/** GST summary and TDS register. Under /admin/invoices, so the same access rule and permission as invoices. */
@RestController
@RequestMapping("/admin/invoices")
public class AdminTaxController {

    private final InvoiceCallerResolver callers;
    private final TaxSummaryService taxSummary;
    private final TdsService tds;

    public AdminTaxController(InvoiceCallerResolver callers, TaxSummaryService taxSummary, TdsService tds) {
        this.callers = callers;
        this.taxSummary = taxSummary;
        this.tds = tds;
    }

    @GetMapping("/tax-summary")
    public TaxSummary summary(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        callers.requireHandler();
        return taxSummary.summary(from, to);
    }

    @GetMapping("/tax-summary/uninvoiced")
    public Uninvoiced uninvoiced(@RequestParam String period) {
        callers.requireHandler();
        return taxSummary.uninvoiced(period);
    }

    @GetMapping("/tds")
    public TdsRegister register(@RequestParam int year) {
        callers.requireHandler();
        return tds.register(year);
    }

    @PostMapping("/tds/{franchiseId}/{period}/deducted")
    public ResponseEntity<Void> deducted(@PathVariable Long franchiseId, @PathVariable String period,
                                         @RequestBody TdsDeductRequest request) {
        tds.markDeducted(franchiseId, period, request, callers.requireHandler());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/tds/{franchiseId}/{period}/deducted")
    public ResponseEntity<Void> undo(@PathVariable Long franchiseId, @PathVariable String period) {
        tds.undo(franchiseId, period, callers.requireHandler());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/tds/{franchiseId}/{period}/certificate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> certificate(@PathVariable Long franchiseId, @PathVariable String period,
                                            @RequestParam String number,
                                            @RequestParam(required = false) MultipartFile file) {
        tds.certificate(franchiseId, period, number, file, callers.requireHandler());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/tds/{franchiseId}/{period}/certificate")
    public ResponseEntity<Resource> download(@PathVariable Long franchiseId, @PathVariable String period) {
        callers.requireHandler();
        TdsService.Certificate certificate = tds.download(franchiseId, period);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(certificate.fileName()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(certificate.file());
    }
}
