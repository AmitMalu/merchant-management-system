package com.project2.ism.Controller.InvoiceControllers;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Model.Invoice.InvoiceNoteType;
import com.project2.ism.Model.Invoice.InvoiceStatus;
import com.project2.ism.Service.Invoice.InvoiceCallerResolver;
import com.project2.ism.Service.Invoice.InvoiceNoteService;
import com.project2.ism.Service.Invoice.InvoiceService;
import com.project2.ism.Service.Invoice.InvoiceSettingsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * Invoices for the admin side. The caller and the permission are checked on the server in every method
 * (InvoiceCallerResolver); the URL rule in SecurityConfig only keeps non-admins out.
 */
@RestController
@RequestMapping("/admin/invoices")
public class AdminInvoiceController {

    private final InvoiceCallerResolver callers;
    private final InvoiceService service;
    private final InvoiceSettingsService settings;

    private final InvoiceNoteService notes;

    public AdminInvoiceController(InvoiceCallerResolver callers, InvoiceService service,
                                  InvoiceSettingsService settings, InvoiceNoteService notes) {
        this.notes = notes;
        this.callers = callers;
        this.service = service;
        this.settings = settings;
    }

    @GetMapping("/summary")
    public Summary summary() {
        callers.requireHandler();
        return service.summary();
    }

    @GetMapping
    public Page list(@RequestParam(required = false) InvoiceStatus status,
                     @RequestParam(required = false) String customerType,
                     @RequestParam(required = false) String period,
                     @RequestParam(required = false) String q,
                     @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        callers.requireHandler();
        return service.list(status, customerType, period, q, page, size);
    }

    @GetMapping("/customers")
    public List<CustomerOption> customers(@RequestParam String type) {
        callers.requireHandler();
        return service.customers(type);
    }

    @GetMapping("/preview")
    public Preview preview(@RequestParam String customerType, @RequestParam Long customerId,
                           @RequestParam String period) {
        callers.requireHandler();
        return service.preview(customerType, customerId, period);
    }

    @GetMapping("/settings")
    public SettingsView settings() {
        callers.requireHandler();
        return settings.view();
    }

    @PutMapping("/settings")
    public SettingsView saveSettings(@RequestBody SettingsRequest request) {
        return settings.save(request, callers.requireSettingsEditor());
    }

    @GetMapping("/notes")
    public NotePage notes(@RequestParam(required = false) InvoiceNoteType type,
                          @RequestParam(required = false) String q,
                          @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        callers.requireHandler();
        return notes.list(type, q, page, size);
    }

    @GetMapping("/{id}/notes/preview")
    public NotePreview notePreview(@PathVariable Long id, @RequestParam String type, @RequestParam BigDecimal amount) {
        callers.requireHandler();
        return notes.preview(id, type, amount, callers.canAdjustWallet());
    }

    @PostMapping("/{id}/notes")
    public Note createNote(@PathVariable Long id, @RequestBody NoteRequest request) {
        String by = callers.requireHandler();
        return notes.create(id, request, by, callers.canAdjustWallet());
    }

    @GetMapping("/{id}")
    public Detail get(@PathVariable Long id) {
        callers.requireHandler();
        return service.get(id);
    }

    @PostMapping
    public Detail create(@RequestBody CreateRequest request) {
        return service.createDraft(request, callers.requireHandler());
    }

    @PostMapping("/{id}/issue")
    public Detail issue(@PathVariable Long id) {
        return service.issue(id, callers.requireHandler());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.deleteDraft(id, callers.requireHandler());
        return ResponseEntity.noContent().build();
    }
}
