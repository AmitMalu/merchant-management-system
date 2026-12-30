package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

/**
 * The last number used in one series of one financial year: "26-27" for invoices, "CN/26-27" and "DN/26-27" for
 * credit and debit notes. GST needs the numbers of a series to run without gaps.
 */
@Entity
@Table(name = "invoice_sequences")
public class InvoiceSequence {

    @Id
    @Column(name = "financial_year", length = 10)
    private String financialYear;

    @Column(name = "last_number", nullable = false)
    private long lastNumber;

    protected InvoiceSequence() {
    }

    public InvoiceSequence(String financialYear) {
        this.financialYear = financialYear;
    }

    public String getFinancialYear() { return financialYear; }
    public long getLastNumber() { return lastNumber; }

    public long next() {
        return ++lastNumber;
    }
}
