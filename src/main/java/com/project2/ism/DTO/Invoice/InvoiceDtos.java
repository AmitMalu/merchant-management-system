package com.project2.ism.DTO.Invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class InvoiceDtos {

    private InvoiceDtos() {
    }

    public record CreateRequest(String customerType, Long customerId, String period) {
    }

    /** logo: a PNG or JPG data URL to replace the logo, "" to remove it, null to leave it as it is. */
    public record SettingsRequest(String legalName, String address, String gstin, String sacCode, String numberPrefix,
                                  String logo) {
    }

    /** ready = invoices can be issued; missing says what still has to be filled in. */
    public record SettingsView(String legalName, String address, String gstin, String sacCode, String numberPrefix,
                               BigDecimal gstRate, boolean ready, List<String> missing, String logo) {
    }

    public record CustomerOption(Long id, String name) {
    }

    public record Line(String serviceType, String description, long count, BigDecimal taxable, BigDecimal cgst,
                       BigDecimal sgst, BigDecimal igst, BigDecimal total) {
    }

    public record Totals(BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal total) {
    }

    /** What an invoice for this customer and month would hold right now. Nothing is saved. */
    public record Preview(String customerName, String period, BigDecimal gstRate, List<Line> lines, Totals totals,
                          List<String> warnings, Long existingInvoiceId, boolean canCreate) {
    }

    public record Party(String name, String tradeName, String gstin, String pan, String address, String email,
                        String phone) {
    }

    public record Detail(Long id, String invoiceNumber, String status, String customerType, Long customerId,
                         String period, LocalDate invoiceDate, Party seller, Party buyer, String sacCode,
                         String placeOfSupplyCode, BigDecimal gstRate, List<Line> lines, Totals totals,
                         String createdBy, LocalDateTime createdAt, String issuedBy, LocalDateTime issuedAt,
                         List<String> warnings, List<String> blockers, List<Note> notes, String logo) {
    }

    public record Row(Long id, String invoiceNumber, String status, String customerType, Long customerId,
                      String customerName, String period, LocalDate invoiceDate, BigDecimal taxable, BigDecimal gst,
                      BigDecimal total) {
    }

    public record Page(List<Row> items, long total) {
    }

    public record Summary(long issuedCount, BigDecimal issuedTotal, BigDecimal issuedGst, long draftCount) {
    }

    public record ApiError(int status, String message, List<String> fieldMessages) {
    }

    /** A credit or debit note. createdBy is null for the customer. */
    public record Note(Long id, String noteNumber, String type, Long invoiceId, String invoiceNumber,
                       String customerName, String reason, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst,
                       BigDecimal igst, BigDecimal total, LocalDate noteDate, boolean walletReturned,
                       String createdBy) {
    }

    /** amount includes GST. requestId is made by the screen, one per form, so a repeat makes no second note. */
    public record NoteRequest(String type, BigDecimal amount, String reason, boolean returnToWallet,
                              String requestId) {
    }

    /**
     * What a note would do. creditable = the most a credit note can still take off; netBefore / netAfter = what the
     * invoice comes to once its notes are counted.
     */
    public record NotePreview(BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal total,
                              BigDecimal creditable, BigDecimal netBefore, BigDecimal netAfter,
                              boolean canReturnToWallet) {
    }

    public record NotePage(List<Note> items, long total) {
    }

    // ---- GST summary

    /** One invoice or note as a GST return lists it. type = INVOICE, CREDIT or DEBIT. */
    public record TaxDocument(LocalDate date, String number, String type, String invoiceNumber, String customerName,
                              String gstin, String placeOfSupply, String sac, BigDecimal gstRate, BigDecimal taxable,
                              BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal total) {
    }

    /**
     * taxableRevenue and cgst/sgst/igst are net: invoices plus debit notes less credit notes. grossGst is the GST of
     * invoices and debit notes, creditReversals the GST of credit notes, netGst the difference.
     */
    public record TaxSummary(LocalDate from, LocalDate to, BigDecimal taxableRevenue, BigDecimal grossGst,
                             BigDecimal creditReversals, BigDecimal netGst, BigDecimal cgst, BigDecimal sgst,
                             BigDecimal igst, List<TaxDocument> documents) {
    }

    /** A customer charged in a month but without an issued invoice for it. */
    public record UninvoicedCustomer(String customerType, Long customerId, String name, BigDecimal amount,
                                     boolean draft) {
    }

    public record Uninvoiced(String period, BigDecimal total, List<UninvoicedCustomer> customers) {
    }

    // ---- TDS on franchise commission

    /**
     * One franchise's commission of one month. status: PENDING (TDS is due and not recorded), DEDUCTED,
     * CERTIFICATE, BELOW_LIMIT, or INCLUDED_LATER (the yearly limit was crossed in a later month, whose TDS covers it).
     */
    public record TdsRow(Long franchiseId, String franchiseName, String pan, String period, BigDecimal commission,
                         BigDecimal cumulative, BigDecimal rate, BigDecimal tdsDue, String status,
                         BigDecimal recordedTds, LocalDate deductedOn, String reference, String certificateNumber,
                         boolean hasFile, boolean monthClosed) {
    }

    public record TdsRegister(int year, String financialYear, BigDecimal rate, BigDecimal limit, List<TdsRow> rows) {
    }

    public record TdsDeductRequest(LocalDate deductedOn, String reference) {
    }
}
