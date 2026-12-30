package com.project2.ism.Model.Invoice;

/** A credit note reduces what an invoice charged; a debit note adds to it. */
public enum InvoiceNoteType {
    CREDIT("CN"),
    DEBIT("DN");

    private final String prefix;

    InvoiceNoteType(String prefix) {
        this.prefix = prefix;
    }

    /** Start of the note's number. Each kind has its own series. */
    public String getPrefix() {
        return prefix;
    }
}
