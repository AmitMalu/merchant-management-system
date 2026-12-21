package com.project2.ism.Model.Chargeback;

/** The kinds of entry on a case timeline. */
public enum ChargebackEventType {
    CASE_RAISED,
    LIEN_MARKED,
    DETAILS_REQUESTED,
    MERCHANT_REPLIED,
    NOTE,
    EMAIL_TO_BANK,
    SENT_TO_BANK,
    BANK_REPLIED,
    CASE_UPDATED,
    WON,
    LOST,
    LIEN_RELEASED,
    WALLET_DEBITED,
    CANCELLED,
    CLOSED
}
