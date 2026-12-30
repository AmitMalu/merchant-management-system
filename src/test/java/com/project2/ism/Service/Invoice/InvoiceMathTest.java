package com.project2.ism.Service.Invoice;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceMathTest {

    private static final BigDecimal RATE = new BigDecimal("18");

    @Test
    void gstIsTakenOutOfTheChargeNotAddedOnTop() {
        InvoiceMath.Split s = InvoiceMath.split(new BigDecimal("25"), RATE, false);

        assertEquals(new BigDecimal("21.19"), s.taxable());
        assertEquals(new BigDecimal("1.91"), s.cgst());
        assertEquals(new BigDecimal("1.90"), s.sgst());
        assertEquals(new BigDecimal("0.00"), s.igst());
        assertEquals(new BigDecimal("25.00"), s.total());
        assertEquals(s.total(), s.taxable().add(s.cgst()).add(s.sgst()));
    }

    @Test
    void anotherStateGetsIgst() {
        InvoiceMath.Split s = InvoiceMath.split(new BigDecimal("118.00"), RATE, true);

        assertEquals(new BigDecimal("100.00"), s.taxable());
        assertEquals(new BigDecimal("18.00"), s.igst());
        assertEquals(new BigDecimal("0.00"), s.cgst());
    }

    @Test
    void theFinancialYearStartsInApril() {
        assertEquals("26-27", InvoiceService.financialYear(LocalDate.of(2026, 4, 1)));
        assertEquals("26-27", InvoiceService.financialYear(LocalDate.of(2027, 3, 31)));
        assertEquals("27-28", InvoiceService.financialYear(LocalDate.of(2027, 4, 1)));
    }
}
