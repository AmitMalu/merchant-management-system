package com.project2.ism.Model.Chargeback;

import java.util.EnumSet;
import java.util.Set;

/**
 * The life of a chargeback case. The names follow the approved flowchart:
 * Raised -> Under Review -> Evidence Required -> Responded -> Won / Lost -> Closed.
 *
 * The allowed moves live here (and nowhere else), so the service can refuse anything that is not on the chart.
 */
public enum ChargebackStatus {
    RAISED("Raised"),
    UNDER_REVIEW("Under Review"),
    EVIDENCE_REQUIRED("Evidence Required"),
    RESPONDED("Responded"),
    WON("Won"),
    LOST("Lost"),
    CLOSED("Closed");

    private final String label;

    ChargebackStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** A case that is still being worked on: its lien is still in place. */
    public boolean isOpen() {
        return this == RAISED || this == UNDER_REVIEW || this == EVIDENCE_REQUIRED || this == RESPONDED;
    }

    public static final Set<ChargebackStatus> OPEN = EnumSet.of(RAISED, UNDER_REVIEW, EVIDENCE_REQUIRED, RESPONDED);

    public boolean canMoveTo(ChargebackStatus next) {
        if (next == null || next == this) {
            return false;
        }
        switch (this) {
            case RAISED:
                return next == UNDER_REVIEW || next == CLOSED;
            case UNDER_REVIEW:
                return next == EVIDENCE_REQUIRED || next == RESPONDED || next == WON || next == LOST || next == CLOSED;
            case EVIDENCE_REQUIRED:
                return next == UNDER_REVIEW || next == RESPONDED || next == WON || next == LOST || next == CLOSED;
            case RESPONDED:
                return next == UNDER_REVIEW || next == EVIDENCE_REQUIRED || next == WON || next == LOST || next == CLOSED;
            case WON:
            case LOST:
                return next == CLOSED;
            default:
                return false;
        }
    }
}
