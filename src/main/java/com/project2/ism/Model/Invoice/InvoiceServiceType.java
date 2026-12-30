package com.project2.ism.Model.Invoice;

/** The charges an invoice can list, one line each. */
public enum InvoiceServiceType {
    TRANSACTION("Transaction processing charges"),
    PAYOUT("Payout charges"),
    CREDIT_CARD("Credit card bill payment charges"),
    BILL_PAYMENT("Bill payment charges");

    private final String description;

    InvoiceServiceType(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
