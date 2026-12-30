package com.project2.ism.Model.Invoice;

/** A draft can be changed or deleted. An issued invoice is final: corrections are made with credit / debit notes. */
public enum InvoiceStatus {
    DRAFT,
    ISSUED
}
