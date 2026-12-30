package com.project2.ism.Controller.InvoiceControllers;

import com.project2.ism.DTO.Invoice.InvoiceDtos.Detail;
import com.project2.ism.DTO.Invoice.InvoiceDtos.Page;
import com.project2.ism.Service.CallerIdentityService;
import com.project2.ism.Service.CustomerRef;
import com.project2.ism.Service.Invoice.InvoiceService;
import org.springframework.web.bind.annotation.*;

/**
 * Invoices for the logged-in merchant or franchise: read only, issued invoices only, their own only. Who they are
 * comes from the login (CallerIdentityService), never from the request.
 */
@RestController
@RequestMapping("/invoices/my")
public class MyInvoiceController {

    private final CallerIdentityService identity;
    private final InvoiceService service;

    public MyInvoiceController(CallerIdentityService identity, InvoiceService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping
    public Page list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        CustomerRef me = identity.currentCustomer();
        return service.myList(me.type(), me.id(), page, size);
    }

    @GetMapping("/{id}")
    public Detail get(@PathVariable Long id) {
        CustomerRef me = identity.currentCustomer();
        return service.myInvoice(me.type(), me.id(), id);
    }
}
