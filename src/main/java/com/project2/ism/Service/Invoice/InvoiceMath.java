package com.project2.ism.Service.Invoice;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * GST on a charge. The charges taken from customers already INCLUDE GST (the transaction reports treat them that
 * way), so the tax is taken out of the amount and never added on top: taxable + gst = the money charged.
 */
public final class InvoiceMath {

    public record Split(BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal total) {
    }

    private InvoiceMath() {
    }

    /** interState: the buyer is in another state, so the whole tax is IGST; otherwise half CGST, half SGST. */
    public static Split split(BigDecimal inclusive, BigDecimal ratePercent, boolean interState) {
        BigDecimal total = inclusive.setScale(2, RoundingMode.HALF_UP);
        BigDecimal gst = total.multiply(ratePercent)
                .divide(BigDecimal.valueOf(100).add(ratePercent), 2, RoundingMode.HALF_UP);
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        if (interState) {
            return new Split(total.subtract(gst), zero, zero, gst, total);
        }
        BigDecimal cgst = gst.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        return new Split(total.subtract(gst), cgst, gst.subtract(cgst), zero, total);
    }
}
