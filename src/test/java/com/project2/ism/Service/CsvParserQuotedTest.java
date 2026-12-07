package com.project2.ism.Service;

import com.project2.ism.Model.VendorTransactions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Paytm "All transactions report" CSV wraps every value in double quotes and writes the date as
 * 04/12/2026 09:41:32 PM. Before, the quoted header names matched no column, every row looked empty and the upload
 * failed with "does not contain any valid transactions".
 */
class CsvParserQuotedTest {

    private static final String HEADER_QUOTED =
            "\"Zone\",\"Store Name\",\"City\",\"TID\",\"MID\",\"Batch No\",\"Transaction ID\",\"Invoice\","
                    + "\"Approval Code\",\"Type\",\"Amount\",\"TIP Amount\",\"Date\",\"Settlement Date\",\"RRN\"";

    private static final String ROW_QUOTED =
            "\"East\",\"SHOP 1\",\"KOLKATA\",\"43148006\",\"'KFI765\",\"12\",\"7409254293\",\"19\","
                    + "\"'021893\",\"SALE\",\"41315\",\"0\",\"04/12/2026 09:41:32 PM\",\"04/12/2026 09:51:14 PM\",\"'000000000046\"";

    private static List<VendorTransactions> parse(String csv) {
        return new CsvParser().parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void quotedVendorFile_isReadAndTheValuesAreClean() {
        List<VendorTransactions> rows = parse(HEADER_QUOTED + "\r\n" + ROW_QUOTED + "\r\n");

        assertEquals(1, rows.size());
        VendorTransactions t = rows.get(0);
        assertEquals("7409254293", t.getTransactionReferenceId());
        assertEquals("KFI765", t.getMid());                       // apostrophe dropped
        assertEquals("43148006", t.getTid());
        assertEquals("021893", t.getAuthCode());
        assertEquals("000000000046", t.getRrn());
        assertEquals(0, new BigDecimal("41315").compareTo(t.getAmount()));
        assertEquals(LocalDateTime.of(2026, 12, 4, 21, 41, 32), t.getDate());   // 09:41:32 PM
        assertEquals("04/12/2026 09:51:14 PM", t.getRef());                      // settlement date kept as text
    }

    @Test
    void quotedVendorFile_withByteOrderMarkAndSeveralRows() {
        String csv = "﻿" + HEADER_QUOTED + "\n" + ROW_QUOTED + "\n" + ROW_QUOTED.replace("7409254293", "7409239662") + "\n\n";

        List<VendorTransactions> rows = parse(csv);

        assertEquals(2, rows.size());
        assertEquals("7409239662", rows.get(1).getTransactionReferenceId());
    }

    @Test
    void plainFileWithoutQuotes_stillWorks() {
        String csv = "Transaction ID,Date,Amount,MID,TID,Store Name\n"
                + "7405252094,26/11/2026 10:00:00,500,'KFI738,43148023,Shop\n";

        List<VendorTransactions> rows = parse(csv);

        assertEquals(1, rows.size());
        assertEquals("7405252094", rows.get(0).getTransactionReferenceId());
        assertEquals("KFI738", rows.get(0).getMid());
        assertEquals(LocalDateTime.of(2026, 11, 26, 10, 0, 0), rows.get(0).getDate());
    }

    @Test
    void quotedValueCanHoldACommaAndAQuote() {
        String csv = "\"Transaction ID\",\"Date\",\"Amount\",\"Store Name\"\n"
                + "\"1\",\"26/11/2026 10:00:00\",\"500\",\"Sharma, Sons \"\"Traders\"\" Pvt\"\n";

        List<VendorTransactions> rows = parse(csv);

        assertEquals(1, rows.size());
        assertEquals("Sharma, Sons \"Traders\" Pvt", rows.get(0).getMerchant());
        assertEquals(0, new BigDecimal("500").compareTo(rows.get(0).getAmount()));
    }

    @Test
    void splitLine_followsTheCsvQuotingRules() {
        assertArrayEquals(new String[]{"a", "b", "c"}, CsvParser.splitLine("a,b,c"));
        assertArrayEquals(new String[]{"a", "", "c", ""}, CsvParser.splitLine("a,,c,"));
        assertArrayEquals(new String[]{"a", "b,c", "d"}, CsvParser.splitLine("\"a\",\"b,c\",\"d\""));
        assertArrayEquals(new String[]{"he said \"hi\""}, CsvParser.splitLine("\"he said \"\"hi\"\"\""));
        assertArrayEquals(new String[]{"5\" pipe", "x"}, CsvParser.splitLine("5\" pipe,x"));   // a quote inside an unquoted value stays
    }

    @Test
    void twelveHourDates_parseInEveryFormTheReportUses() {
        String header = "Transaction ID,Date,Amount";
        assertEquals(LocalDateTime.of(2026, 12, 4, 21, 41, 32), parse(header + "\n1,04/12/2026 09:41:32 PM,1\n").get(0).getDate());
        assertEquals(LocalDateTime.of(2026, 12, 4, 12, 35, 10), parse(header + "\n1,04/12/2026 12:35:10 PM,1\n").get(0).getDate());
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 5, 0), parse(header + "\n1,04/12/2026 12:05:00 AM,1\n").get(0).getDate());
        assertEquals(LocalDateTime.of(2026, 12, 4, 9, 41, 0), parse(header + "\n1,04/12/2026 9:41 am,1\n").get(0).getDate());
        // the same value after Excel re-saved it
        assertEquals(LocalDateTime.of(2026, 12, 4, 21, 41, 0), parse(header + "\n1,04-12-2026  9.41.PM,1\n").get(0).getDate());
        assertEquals(LocalDateTime.of(2026, 12, 4, 11, 49, 0), parse(header + "\n1,04-12-2026  11.49.AM,1\n").get(0).getDate());
    }

    @Test
    void dateFormatsThatWorkedBeforeAreUnchanged() {
        String header = "Transaction ID,Date,Amount";
        assertEquals(LocalDateTime.of(2026, 11, 26, 15, 30, 45), parse(header + "\n1,26/11/2026 15:30:45,1\n").get(0).getDate());
        assertEquals(LocalDateTime.of(2026, 11, 26, 15, 30, 0), parse(header + "\n1,26-11-2026 15:30,1\n").get(0).getDate());
    }

    @Test
    void anUnreadableDateStillStopsTheFileWithAClearMessage() {
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> parse("Transaction ID,Date,Amount\n1,not a date,1\n"));
        assertTrue(e.getMessage().contains("Invalid date format"));
    }
}
