package com.project2.ism.Model.Chargeback;

/** The reason codes shown in the filter (the same five as the reference screens, plus Other). */
public enum ChargebackReason {
    FRAUDULENT_TRANSACTION("Fraudulent Transaction"),
    SERVICE_NOT_RECEIVED("Service Not Received"),
    DUPLICATE_CHARGE("Duplicate Charge"),
    PROCESSING_ERROR("Processing Error"),
    UNRECOGNIZED_CHARGE("Unrecognized Charge"),
    OTHER("Other");

    private final String label;

    ChargebackReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
