package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Bbps.BbpsTransaction;
import com.project2.ism.Model.CreditCard.CreditCardBillTransaction;
import com.project2.ism.Model.Invoice.*;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Repository.InvoiceChargeRepository;
import com.project2.ism.Repository.InvoiceNoteRepository;
import com.project2.ism.Repository.InvoiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * GST summary for a filing period, from the issued invoices and notes dated in it (the way a GST return lists them),
 * and the charges that have no issued invoice yet. Reads only.
 */
@Service
public class TaxSummaryService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final InvoiceRepository invoices;
    private final InvoiceNoteRepository notes;
    private final InvoiceChargeRepository charges;

    public TaxSummaryService(InvoiceRepository invoices, InvoiceNoteRepository notes, InvoiceChargeRepository charges) {
        this.invoices = invoices;
        this.notes = notes;
        this.charges = charges;
    }

    @Transactional(readOnly = true)
    public TaxSummary summary(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw InvoiceApiException.badRequest("Choose a period: the start date must not be after the end date.");
        }
        if (ChronoUnit.DAYS.between(from, to) > 400) {
            throw InvoiceApiException.badRequest("Choose a period of one year or less.");
        }
        List<TaxDocument> documents = new ArrayList<>();
        for (Invoice i : invoices.findByStatusAndInvoiceDateBetweenOrderByInvoiceDateAscIdAsc(
                InvoiceStatus.ISSUED, from, to)) {
            documents.add(new TaxDocument(i.getInvoiceDate(), i.getInvoiceNumber(), "INVOICE", i.getInvoiceNumber(),
                    i.getBuyerName(), i.getBuyerGstin(), i.getPlaceOfSupplyCode(), i.getSacCode(), i.getGstRate(),
                    i.getTaxable(), i.getCgst(), i.getSgst(), i.getIgst(), i.getTotal()));
        }
        for (InvoiceNote n : notes.findDated(from, to)) {
            Invoice i = n.getInvoice();
            documents.add(new TaxDocument(n.getNoteDate(), n.getNoteNumber(), n.getNoteType().name(),
                    i.getInvoiceNumber(), i.getBuyerName(), i.getBuyerGstin(), i.getPlaceOfSupplyCode(),
                    i.getSacCode(), i.getGstRate(), n.getTaxable(), n.getCgst(), n.getSgst(), n.getIgst(),
                    n.getTotal()));
        }
        documents.sort(Comparator.comparing(TaxDocument::date).thenComparing(TaxDocument::number));

        BigDecimal taxable = ZERO, cgst = ZERO, sgst = ZERO, igst = ZERO, gross = ZERO, reversed = ZERO;
        for (TaxDocument d : documents) {
            boolean credit = "CREDIT".equals(d.type());
            BigDecimal tax = d.cgst().add(d.sgst()).add(d.igst());
            taxable = credit ? taxable.subtract(d.taxable()) : taxable.add(d.taxable());
            cgst = credit ? cgst.subtract(d.cgst()) : cgst.add(d.cgst());
            sgst = credit ? sgst.subtract(d.sgst()) : sgst.add(d.sgst());
            igst = credit ? igst.subtract(d.igst()) : igst.add(d.igst());
            if (credit) {
                reversed = reversed.add(tax);
            } else {
                gross = gross.add(tax);
            }
        }
        return new TaxSummary(from, to, taxable, gross, reversed, gross.subtract(reversed), cgst, sgst, igst,
                documents);
    }

    /** Who was charged in a month but has no issued invoice for it: GST is due on those charges too. */
    @Transactional(readOnly = true)
    public Uninvoiced uninvoiced(String period) {
        YearMonth month;
        try {
            month = YearMonth.parse(period == null ? "" : period.trim());
        } catch (DateTimeException e) {
            throw InvoiceApiException.badRequest("Choose the month.");
        }
        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.plusMonths(1).atDay(1).atStartOfDay();

        // key "TYPE:id"; the same four sources an invoice is built from
        Map<String, BigDecimal> charged = new LinkedHashMap<>();
        for (Object[] r : charges.settlementByMerchant(from, to)) {
            add(charged, InvoiceService.MERCHANT, r[0], r[1]);
        }
        for (Object[] r : charges.payoutByCustomer(PayoutTransaction.PayoutStatus.SUCCESS, from, to)) {
            add(charged, r[0], r[1], r[2]);
        }
        for (Object[] r : charges.creditCardByCustomer(CreditCardBillTransaction.Status.SUCCESS, from, to)) {
            add(charged, r[0], r[1], r[2]);
        }
        for (Object[] r : charges.billPaymentByMerchant(BbpsTransaction.BbpsStatus.SUCCESS, from, to)) {
            add(charged, InvoiceService.MERCHANT, r[0], r[1]);
        }

        Set<String> issued = new HashSet<>();
        Set<String> drafts = new HashSet<>();
        for (Invoice i : invoices.findByPeriod(month.toString())) {
            (i.getStatus() == InvoiceStatus.ISSUED ? issued : drafts).add(i.getCustomerType() + ":" + i.getCustomerId());
        }
        Map<String, String> names = new HashMap<>();
        charges.merchantNames().forEach(r -> names.put(InvoiceService.MERCHANT + ":" + r[0], (String) r[1]));
        charges.franchiseNames().forEach(r -> names.put(InvoiceService.FRANCHISE + ":" + r[0], (String) r[1]));

        List<UninvoicedCustomer> customers = new ArrayList<>();
        BigDecimal total = ZERO;
        for (Map.Entry<String, BigDecimal> e : charged.entrySet()) {
            if (issued.contains(e.getKey())) {
                continue;
            }
            String[] key = e.getKey().split(":");
            customers.add(new UninvoicedCustomer(key[0], Long.valueOf(key[1]), names.get(e.getKey()), e.getValue(),
                    drafts.contains(e.getKey())));
            total = total.add(e.getValue());
        }
        customers.sort(Comparator.comparing(UninvoicedCustomer::amount).reversed());
        return new Uninvoiced(month.toString(), total, customers);
    }

    private static void add(Map<String, BigDecimal> charged, Object type, Object id, Object amount) {
        if (type == null || id == null || amount == null) {
            return;
        }
        charged.merge(type.toString().toUpperCase(Locale.ROOT) + ":" + id,
                new BigDecimal(amount.toString()).setScale(2, RoundingMode.HALF_UP), BigDecimal::add);
    }
}
