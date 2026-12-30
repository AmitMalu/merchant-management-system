package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Bbps.BbpsTransaction;
import com.project2.ism.Model.ContactPerson;
import com.project2.ism.Model.CreditCard.CreditCardBillTransaction;
import com.project2.ism.Model.Invoice.*;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Model.Users.CustomerBase;
import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

/**
 * GST invoices for the charges a merchant or franchise paid in one month: one line per service, built from the
 * charges already taken. No money moves here.
 *
 * A draft can be made at any time and deleted. It is ISSUED (numbered and final) only when the month is over, our
 * company details are complete and nothing of that month is still pending; the amounts are worked out again at that
 * moment.
 */
@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    static final String MERCHANT = "MERCHANT";
    static final String FRANCHISE = "FRANCHISE";

    private final InvoiceRepository invoices;
    private final InvoiceSequenceRepository sequences;
    private final InvoiceChargeRepository charges;
    private final InvoiceSettingsService settingsService;
    private final MerchantRepository merchants;
    private final FranchiseRepository franchises;
    private final InvoiceNoteRepository notes;

    public InvoiceService(InvoiceRepository invoices, InvoiceSequenceRepository sequences,
                          InvoiceChargeRepository charges, InvoiceSettingsService settingsService,
                          MerchantRepository merchants, FranchiseRepository franchises, InvoiceNoteRepository notes) {
        this.invoices = invoices;
        this.sequences = sequences;
        this.charges = charges;
        this.settingsService = settingsService;
        this.merchants = merchants;
        this.franchises = franchises;
        this.notes = notes;
    }

    LocalDate today() {
        return LocalDate.now();
    }

    // ---------------------------------------------------------------- reading

    @Transactional(readOnly = true)
    public List<CustomerOption> customers(String customerType) {
        List<Object[]> rows = MERCHANT.equals(type(customerType)) ? charges.merchantNames() : charges.franchiseNames();
        return rows.stream().map(r -> new CustomerOption((Long) r[0], (String) r[1])).toList();
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        Object[] issued = invoices.totals(InvoiceStatus.ISSUED).get(0);
        Object[] drafts = invoices.totals(InvoiceStatus.DRAFT).get(0);
        return new Summary((Long) issued[0], money(issued[1]), money(issued[2]), (Long) drafts[0]);
    }

    @Transactional(readOnly = true)
    public Page list(InvoiceStatus status, String customerType, String period, String q, int page, int size) {
        String type = customerType == null || customerType.isBlank() ? null : type(customerType);
        String month = period == null || period.isBlank() ? null : month(period).toString();
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        var result = invoices.search(status, type, month, like,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new Page(result.getContent().stream().map(InvoiceService::row).toList(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public Detail get(Long id) {
        return detail(invoices.findById(id).orElseThrow(() -> InvoiceApiException.notFound("Invoice not found.")));
    }

    @Transactional(readOnly = true)
    public Preview preview(String customerType, Long customerId, String period) {
        String type = type(customerType);
        YearMonth month = month(period);
        CustomerBase customer = customer(type, customerId);
        Invoice scratch = new Invoice();
        fill(scratch, type, customerId, month, customer, settingsService.current());
        Long existing = invoices.findByCustomerTypeAndCustomerIdAndPeriod(type, customerId, month.toString())
                .map(Invoice::getId).orElse(null);
        return new Preview(tradeName(customer), month.toString(), scratch.getGstRate(), lines(scratch), totals(scratch),
                warnings(scratch, month), existing, existing == null && !scratch.getLines().isEmpty());
    }

    // ---------------------------------------------------------------- the customer's own invoices

    /** Issued invoices of one merchant or franchise. The caller's type and id come from the login, never the request. */
    @Transactional(readOnly = true)
    public Page myList(String customerType, Long customerId, int page, int size) {
        var result = invoices.findByCustomerTypeAndCustomerIdAndStatusOrderByPeriodDesc(customerType, customerId,
                InvoiceStatus.ISSUED, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new Page(result.getContent().stream().map(InvoiceService::row).toList(), result.getTotalElements());
    }

    /** A draft, or somebody else's invoice, answers "not found": the caller learns nothing about it. */
    @Transactional(readOnly = true)
    public Detail myInvoice(String customerType, Long customerId, Long id) {
        Invoice invoice = invoices.findByIdAndCustomerTypeAndCustomerIdAndStatus(id, customerType, customerId,
                        InvoiceStatus.ISSUED)
                .orElseThrow(() -> InvoiceApiException.notFound("Invoice not found."));
        Detail d = detail(invoice);
        // who made and issued it are our staff's logins: not for the customer
        return new Detail(d.id(), d.invoiceNumber(), d.status(), d.customerType(), d.customerId(), d.period(),
                d.invoiceDate(), d.seller(), d.buyer(), d.sacCode(), d.placeOfSupplyCode(), d.gstRate(), d.lines(),
                d.totals(), null, null, null, null, List.of(), List.of(),
                notes.findByInvoiceIdOrderById(id).stream().map(n -> InvoiceNoteService.view(n, false)).toList(),
                d.logo());
    }

    // ---------------------------------------------------------------- changing

    @Transactional
    public Detail createDraft(CreateRequest request, String by) {
        String type = type(request.customerType());
        YearMonth month = month(request.period());
        CustomerBase customer = customer(type, request.customerId());
        if (invoices.findByCustomerTypeAndCustomerIdAndPeriod(type, request.customerId(), month.toString()).isPresent()) {
            throw InvoiceApiException.conflict("There is already an invoice for this customer for " + month + ".");
        }
        Invoice invoice = new Invoice();
        fill(invoice, type, request.customerId(), month, customer, settingsService.current());
        if (invoice.getLines().isEmpty()) {
            throw InvoiceApiException.badRequest("No charges were taken from this customer in " + month + ".");
        }
        invoice.setStatus(InvoiceStatus.DRAFT);
        invoice.setCreatedBy(by);
        invoice.setCreatedAt(LocalDateTime.now());
        return detail(invoices.save(invoice));
    }

    @Transactional
    public Detail issue(Long id, String by) {
        Invoice invoice = invoices.findByIdForUpdate(id)
                .orElseThrow(() -> InvoiceApiException.notFound("Invoice not found."));
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw InvoiceApiException.conflict("This invoice is already issued.");
        }
        InvoiceSettings settings = settingsService.current();
        YearMonth month = YearMonth.parse(invoice.getPeriod());
        List<String> blockers = blockers(invoice, settings);
        if (!blockers.isEmpty()) {
            throw InvoiceApiException.validation(blockers);
        }

        // Work the amounts out again: the draft may be days old.
        CustomerBase customer = customer(invoice.getCustomerType(), invoice.getCustomerId());
        fill(invoice, invoice.getCustomerType(), invoice.getCustomerId(), month, customer, settings);
        if (invoice.getLines().isEmpty()) {
            throw InvoiceApiException.badRequest("No charges are left for this month. Delete the draft.");
        }

        LocalDate date = today();
        String year = financialYear(date);
        InvoiceSequence sequence = sequences.findForUpdate(year)
                .orElseGet(() -> sequences.saveAndFlush(new InvoiceSequence(year)));
        invoice.setInvoiceNumber(String.format("%s/%s/%06d", settings.getNumberPrefix(), year, sequence.next()));
        invoice.setInvoiceDate(date);
        invoice.setStatus(InvoiceStatus.ISSUED);
        invoice.setIssuedBy(by);
        invoice.setIssuedAt(LocalDateTime.now());
        log.info("Invoice {} issued by {} | {}:{} | {} | total={}", invoice.getInvoiceNumber(), by,
                invoice.getCustomerType(), invoice.getCustomerId(), invoice.getPeriod(), invoice.getTotal());
        return detail(invoice);
    }

    @Transactional
    public void deleteDraft(Long id, String by) {
        Invoice invoice = invoices.findByIdForUpdate(id)
                .orElseThrow(() -> InvoiceApiException.notFound("Invoice not found."));
        if (invoice.getStatus() != InvoiceStatus.DRAFT) {
            throw InvoiceApiException.conflict("An issued invoice cannot be deleted.");
        }
        log.info("Draft invoice {} deleted by {}", id, by);
        invoices.delete(invoice);
    }

    // ---------------------------------------------------------------- building

    /** Puts today's seller, buyer and charges on the invoice. */
    private void fill(Invoice invoice, String type, Long customerId, YearMonth month, CustomerBase customer,
                      InvoiceSettings settings) {
        BigDecimal rate = settingsService.gstRate();
        String sellerGstin = settings.getGstin() == null ? "" : settings.getGstin();
        String buyerGstin = gstin(customer);

        invoice.setCustomerType(type);
        invoice.setCustomerId(customerId);
        invoice.setPeriod(month.toString());
        invoice.setSellerName(settings.getLegalName());
        invoice.setSellerAddress(settings.getAddress());
        invoice.setSellerGstin(sellerGstin);
        invoice.setSacCode(settings.getSacCode());
        invoice.setBuyerName(isBlank(customer.getLegalName()) ? tradeName(customer) : customer.getLegalName().trim());
        invoice.setBuyerTradeName(tradeName(customer));
        invoice.setBuyerGstin(buyerGstin);
        invoice.setBuyerPan(customer.getPanNumber());
        invoice.setBuyerAddress(cut(customer.getAddress(), 500));
        ContactPerson contact = customer.getContactPerson();
        invoice.setBuyerEmail(contact == null ? null : contact.getEmail());
        invoice.setBuyerPhone(contact == null ? null : contact.getPhoneNumber());

        // The state is the first two digits of a GSTIN. A buyer without one is treated as being in our state.
        String sellerState = sellerGstin.length() >= 2 ? sellerGstin.substring(0, 2) : null;
        String buyerState = buyerGstin != null ? buyerGstin.substring(0, 2) : sellerState;
        boolean interState = sellerState != null && !sellerState.equals(buyerState);
        invoice.setPlaceOfSupplyCode(buyerState);
        invoice.setGstRate(rate);

        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.plusMonths(1).atDay(1).atStartOfDay();
        Map<InvoiceServiceType, Object[]> found = new LinkedHashMap<>();
        if (MERCHANT.equals(type)) {
            found.put(InvoiceServiceType.TRANSACTION, charges.settlementCharges(customerId, from, to).get(0));
        }
        found.put(InvoiceServiceType.PAYOUT, charges.payoutCharges(type, customerId,
                PayoutTransaction.PayoutStatus.SUCCESS, from, to).get(0));
        found.put(InvoiceServiceType.CREDIT_CARD, charges.creditCardCharges(type, customerId,
                CreditCardBillTransaction.Status.SUCCESS, from, to).get(0));
        if (MERCHANT.equals(type)) {
            found.put(InvoiceServiceType.BILL_PAYMENT, charges.billPaymentCharges(customerId,
                    BbpsTransaction.BbpsStatus.SUCCESS, from, to).get(0));
        }

        invoice.getLines().clear();
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        BigDecimal taxable = zero, cgst = zero, sgst = zero, igst = zero, total = zero;
        for (Map.Entry<InvoiceServiceType, Object[]> entry : found.entrySet()) {
            BigDecimal amount = money(entry.getValue()[0]);
            if (amount.signum() <= 0) {
                continue;
            }
            InvoiceMath.Split split = InvoiceMath.split(amount, rate, interState);
            InvoiceLine line = new InvoiceLine();
            line.setInvoice(invoice);
            line.setServiceType(entry.getKey());
            line.setDescription(entry.getKey().getDescription());
            line.setTxnCount((Long) entry.getValue()[1]);
            line.setTaxable(split.taxable());
            line.setCgst(split.cgst());
            line.setSgst(split.sgst());
            line.setIgst(split.igst());
            line.setTotal(split.total());
            invoice.getLines().add(line);
            taxable = taxable.add(split.taxable());
            cgst = cgst.add(split.cgst());
            sgst = sgst.add(split.sgst());
            igst = igst.add(split.igst());
            total = total.add(split.total());
        }
        invoice.setTaxable(taxable);
        invoice.setCgst(cgst);
        invoice.setSgst(sgst);
        invoice.setIgst(igst);
        invoice.setTotal(total);
    }

    /** How many payouts and bill payments of the month have no final result yet. */
    private long pending(String type, Long customerId, YearMonth month) {
        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.plusMonths(1).atDay(1).atStartOfDay();
        long count = (Long) charges.payoutCharges(type, customerId, PayoutTransaction.PayoutStatus.PENDING, from, to)
                .get(0)[1];
        count += (Long) charges.creditCardCharges(type, customerId, CreditCardBillTransaction.Status.PENDING, from, to)
                .get(0)[1];
        if (MERCHANT.equals(type)) {
            count += (Long) charges.billPaymentCharges(customerId, BbpsTransaction.BbpsStatus.PENDING, from, to)
                    .get(0)[1];
        }
        return count;
    }

    /** Why a draft cannot be issued yet. */
    private List<String> blockers(Invoice invoice, InvoiceSettings settings) {
        List<String> blockers = new ArrayList<>();
        YearMonth month = YearMonth.parse(invoice.getPeriod());
        if (!month.isBefore(YearMonth.from(today()))) {
            blockers.add("The month is not over yet. Issue this invoice from " + month.plusMonths(1).atDay(1) + ".");
        }
        List<String> missing = settingsService.missing(settings);
        if (!missing.isEmpty()) {
            blockers.add("Fill in Invoice Settings first: " + String.join(", ", missing) + ".");
        }
        long pending = pending(invoice.getCustomerType(), invoice.getCustomerId(), month);
        if (pending > 0) {
            blockers.add(pending + " payment(s) of this month are still pending. Their charges are not final yet.");
        }
        return blockers;
    }

    private List<String> warnings(Invoice invoice, YearMonth month) {
        List<String> warnings = new ArrayList<>();
        if (invoice.getBuyerGstin() == null) {
            warnings.add("No valid GST number on file for this customer: the invoice is made without one, "
                    + "with CGST + SGST.");
        }
        if (isBlank(invoice.getBuyerAddress())) {
            warnings.add("No address on file for this customer.");
        }
        if (!month.isBefore(YearMonth.from(today()))) {
            warnings.add("The month is still running: the amounts will change until it ends.");
        }
        return warnings;
    }

    // ---------------------------------------------------------------- mapping

    private Detail detail(Invoice i) {
        boolean draft = i.getStatus() == InvoiceStatus.DRAFT;
        Party seller = new Party(i.getSellerName(), null, i.getSellerGstin(), null, i.getSellerAddress(), null, null);
        Party buyer = new Party(i.getBuyerName(), i.getBuyerTradeName(), i.getBuyerGstin(), i.getBuyerPan(),
                i.getBuyerAddress(), i.getBuyerEmail(), i.getBuyerPhone());
        return new Detail(i.getId(), i.getInvoiceNumber(), i.getStatus().name(), i.getCustomerType(),
                i.getCustomerId(), i.getPeriod(), i.getInvoiceDate(), seller, buyer, i.getSacCode(),
                i.getPlaceOfSupplyCode(), i.getGstRate(), lines(i), totals(i), i.getCreatedBy(), i.getCreatedAt(),
                i.getIssuedBy(), i.getIssuedAt(),
                draft ? warnings(i, YearMonth.parse(i.getPeriod())) : List.of(),
                draft ? blockers(i, settingsService.current()) : List.of(),
                draft ? List.of()
                        : notes.findByInvoiceIdOrderById(i.getId()).stream()
                                .map(n -> InvoiceNoteService.view(n, true)).toList(),
                settingsService.current().getLogo());
    }

    private static List<Line> lines(Invoice invoice) {
        return invoice.getLines().stream()
                .sorted(Comparator.comparing(InvoiceLine::getServiceType))
                .map(l -> new Line(l.getServiceType().name(), l.getDescription(), l.getTxnCount(), l.getTaxable(),
                        l.getCgst(), l.getSgst(), l.getIgst(), l.getTotal()))
                .toList();
    }

    private static Totals totals(Invoice i) {
        return new Totals(i.getTaxable(), i.getCgst(), i.getSgst(), i.getIgst(), i.getTotal());
    }

    private static Row row(Invoice i) {
        return new Row(i.getId(), i.getInvoiceNumber(), i.getStatus().name(), i.getCustomerType(), i.getCustomerId(),
                i.getBuyerTradeName(), i.getPeriod(), i.getInvoiceDate(), i.getTaxable(),
                i.getCgst().add(i.getSgst()).add(i.getIgst()), i.getTotal());
    }

    // ---------------------------------------------------------------- small helpers

    private CustomerBase customer(String type, Long id) {
        if (id == null) {
            throw InvoiceApiException.badRequest("Choose the customer.");
        }
        Optional<? extends CustomerBase> found = MERCHANT.equals(type) ? merchants.findById(id) : franchises.findById(id);
        return found.orElseThrow(() -> InvoiceApiException.notFound("Customer not found."));
    }

    private static String tradeName(CustomerBase customer) {
        String name = customer instanceof Merchant m ? m.getBusinessName() : ((Franchise) customer).getFranchiseName();
        return name == null || name.isBlank() ? customer.getLegalName() : name;
    }

    /** The customer's GSTIN when it looks like one, otherwise null (it is free text on the onboarding form). */
    private static String gstin(CustomerBase customer) {
        String value = customer.getGstNumber() == null ? "" : customer.getGstNumber().trim().toUpperCase(Locale.ROOT);
        return InvoiceSettingsService.GSTIN.matcher(value).matches() ? value : null;
    }

    private static String type(String customerType) {
        String type = customerType == null ? "" : customerType.trim().toUpperCase(Locale.ROOT);
        if (!MERCHANT.equals(type) && !FRANCHISE.equals(type)) {
            throw InvoiceApiException.badRequest("Choose merchant or franchise.");
        }
        return type;
    }

    private YearMonth month(String period) {
        YearMonth month;
        try {
            month = YearMonth.parse(period == null ? "" : period.trim());
        } catch (DateTimeException e) {
            throw InvoiceApiException.badRequest("Choose the month.");
        }
        if (month.isAfter(YearMonth.from(today()))) {
            throw InvoiceApiException.badRequest("That month has not started yet.");
        }
        return month;
    }

    /** The Indian financial year, April to March, as "26-27". */
    static String financialYear(LocalDate date) {
        int start = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d-%02d", start % 100, (start + 1) % 100);
    }

    private static BigDecimal money(Object value) {
        return new BigDecimal(value.toString()).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
