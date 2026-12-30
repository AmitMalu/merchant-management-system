package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Invoice.*;
import com.project2.ism.Repository.InvoiceNoteRepository;
import com.project2.ism.Repository.InvoiceRepository;
import com.project2.ism.Repository.InvoiceSequenceRepository;
import com.project2.ism.Service.WalletAdjustmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Credit and debit notes against issued invoices. A credit note can, when the admin ticks it, also put its amount back
 * into the customer's wallet (through the same service as the Wallet Adjustment screen, so the wallet statement and the
 * reports see an ordinary admin credit). A debit note never takes money from a wallet.
 *
 * The invoice row is locked first, so two admins cannot credit more than the invoice between them; note, number and
 * wallet credit are one database transaction.
 */
@Service
public class InvoiceNoteService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceNoteService.class);
    private static final BigDecimal LARGEST = new BigDecimal("100000000");

    private final InvoiceNoteRepository notes;
    private final InvoiceRepository invoices;
    private final InvoiceSequenceRepository sequences;
    private final WalletAdjustmentService wallets;

    public InvoiceNoteService(InvoiceNoteRepository notes, InvoiceRepository invoices,
                              InvoiceSequenceRepository sequences, WalletAdjustmentService wallets) {
        this.notes = notes;
        this.invoices = invoices;
        this.sequences = sequences;
        this.wallets = wallets;
    }

    LocalDate today() {
        return LocalDate.now();
    }

    @Transactional(readOnly = true)
    public NotePage list(InvoiceNoteType type, String q, int page, int size) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        var result = notes.search(type, like, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new NotePage(result.getContent().stream().map(n -> view(n, true)).toList(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public NotePreview preview(Long invoiceId, String type, BigDecimal amount, boolean mayReturnToWallet) {
        Invoice invoice = issued(invoices.findById(invoiceId)
                .orElseThrow(() -> InvoiceApiException.notFound("Invoice not found.")));
        InvoiceNoteType noteType = type(type);
        BigDecimal value = amount(amount);
        InvoiceMath.Split split = split(invoice, value);
        BigDecimal credited = notes.sumByInvoice(invoiceId, InvoiceNoteType.CREDIT);
        BigDecimal net = invoice.getTotal().add(notes.sumByInvoice(invoiceId, InvoiceNoteType.DEBIT))
                .subtract(credited);
        BigDecimal after = noteType == InvoiceNoteType.CREDIT ? net.subtract(value) : net.add(value);
        return new NotePreview(split.taxable(), split.cgst(), split.sgst(), split.igst(), split.total(),
                money(net), money(net), money(after), mayReturnToWallet);
    }

    @Transactional
    public Note create(Long invoiceId, NoteRequest request, String by, boolean mayReturnToWallet) {
        InvoiceNoteType type = type(request.type());
        BigDecimal value = amount(request.amount());
        String reason = request.reason() == null ? "" : request.reason().trim();
        if (reason.length() < 3 || reason.length() > 250) {
            throw InvoiceApiException.badRequest("Write the reason (3 to 250 characters).");
        }
        String requestId = request.requestId() == null ? "" : request.requestId().trim();
        if (requestId.isEmpty() || requestId.length() > 64) {
            throw InvoiceApiException.badRequest("Reload the page and try again.");
        }
        if (request.returnToWallet() && type != InvoiceNoteType.CREDIT) {
            throw InvoiceApiException.badRequest("Only a credit note can return money to the wallet.");
        }
        if (request.returnToWallet() && !mayReturnToWallet) {
            throw InvoiceApiException.forbidden("You need the " + InvoiceCallerResolver.WALLET_PERMISSION
                    + " permission to return money to a wallet.");
        }

        Invoice invoice = issued(invoices.findByIdForUpdate(invoiceId)
                .orElseThrow(() -> InvoiceApiException.notFound("Invoice not found.")));
        // Looked up after the lock: a repeat of the same request finds the note the first one made.
        InvoiceNote earlier = notes.findByRequestId(requestId).orElse(null);
        if (earlier != null) {
            if (!earlier.getInvoice().getId().equals(invoiceId)) {
                throw InvoiceApiException.conflict("Reload the page and try again.");
            }
            return view(earlier, true);
        }

        if (type == InvoiceNoteType.CREDIT) {
            BigDecimal left = invoice.getTotal().add(notes.sumByInvoice(invoiceId, InvoiceNoteType.DEBIT))
                    .subtract(notes.sumByInvoice(invoiceId, InvoiceNoteType.CREDIT));
            if (value.compareTo(left) > 0) {
                throw InvoiceApiException.badRequest("A credit note on this invoice can be at most Rs. "
                        + money(left) + ".");
            }
        }

        LocalDate date = today();
        String series = type.getPrefix() + "/" + InvoiceService.financialYear(date);
        InvoiceSequence sequence = sequences.findForUpdate(series)
                .orElseGet(() -> sequences.saveAndFlush(new InvoiceSequence(series)));
        InvoiceMath.Split split = split(invoice, value);

        InvoiceNote note = new InvoiceNote();
        note.setNoteNumber(String.format("%s/%06d", series, sequence.next()));
        note.setNoteType(type);
        note.setInvoice(invoice);
        note.setReason(reason);
        note.setTaxable(split.taxable());
        note.setCgst(split.cgst());
        note.setSgst(split.sgst());
        note.setIgst(split.igst());
        note.setTotal(split.total());
        note.setNoteDate(date);
        note.setWalletReturned(request.returnToWallet());
        note.setRequestId(requestId);
        note.setCreatedBy(by);
        note.setCreatedAt(LocalDateTime.now());
        note = notes.saveAndFlush(note);

        if (request.returnToWallet()) {
            String remark = "Credit note " + note.getNoteNumber() + " for invoice " + invoice.getInvoiceNumber();
            if (InvoiceService.MERCHANT.equals(invoice.getCustomerType())) {
                wallets.adjustMerchantWallet(invoice.getCustomerId(), "CREDIT", split.total(), remark);
            } else {
                wallets.adjustFranchiseWallet(invoice.getCustomerId(), "CREDIT", split.total(), remark);
            }
        }
        log.info("Invoice note {} made by {} | invoice={} | {}:{} | amount={} | walletReturned={}",
                note.getNoteNumber(), by, invoice.getInvoiceNumber(), invoice.getCustomerType(),
                invoice.getCustomerId(), split.total(), note.isWalletReturned());
        return view(note, true);
    }

    // ---------------------------------------------------------------- helpers

    static Note view(InvoiceNote n, boolean forStaff) {
        Invoice i = n.getInvoice();
        List<BigDecimal> m = List.of(n.getTaxable(), n.getCgst(), n.getSgst(), n.getIgst(), n.getTotal());
        return new Note(n.getId(), n.getNoteNumber(), n.getNoteType().name(), i.getId(), i.getInvoiceNumber(),
                i.getBuyerTradeName(), n.getReason(), m.get(0), m.get(1), m.get(2), m.get(3), m.get(4),
                n.getNoteDate(), n.isWalletReturned(), forStaff ? n.getCreatedBy() : null);
    }

    private static Invoice issued(Invoice invoice) {
        if (invoice.getStatus() != InvoiceStatus.ISSUED) {
            throw InvoiceApiException.conflict("A note can be made only for an issued invoice.");
        }
        return invoice;
    }

    /** GST at the invoice's own rate, and IGST or CGST + SGST the way the invoice had it. */
    private static InvoiceMath.Split split(Invoice invoice, BigDecimal amount) {
        String seller = invoice.getSellerGstin();
        boolean interState = seller != null && seller.length() >= 2
                && !seller.substring(0, 2).equals(invoice.getPlaceOfSupplyCode());
        return InvoiceMath.split(amount, invoice.getGstRate(), interState);
    }

    private static InvoiceNoteType type(String type) {
        try {
            return InvoiceNoteType.valueOf(type == null ? "" : type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw InvoiceApiException.badRequest("Choose credit note or debit note.");
        }
    }

    private static BigDecimal amount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2
                || amount.compareTo(LARGEST) > 0) {
            throw InvoiceApiException.badRequest("Enter an amount above zero, with at most two decimals.");
        }
        return money(amount);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
