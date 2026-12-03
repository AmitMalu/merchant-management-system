package com.project2.ism.Service;

import com.project2.ism.Model.VendorTransactions;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An Excel sheet can carry a leading apostrophe on text cells ('KFI738, '7405252094). The Excel upload now drops it,
 * like the CSV upload already did, so the saved values are clean.
 */
class ExcelApostropheUploadTest {

    private static byte[] sheetWith(String txnId, String mid, String tid, String merchant) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("t");
            String[] head = {"Transaction ID", "Date", "Amount", "MID", "TID", "Store Name"};
            String[] row1 = {txnId, "26/11/2026 10:00", "500", mid, tid, merchant};
            Row h = sheet.createRow(0);
            Row r = sheet.createRow(1);
            for (int i = 0; i < head.length; i++) {
                h.createCell(i).setCellValue(head[i]);
                r.createCell(i).setCellValue(row1[i]);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void excelUpload_dropsTheApostropheFromTheIdentifiers() throws Exception {
        List<VendorTransactions> rows = new ExcelParser()
                .parse(new ByteArrayInputStream(sheetWith("'7405252094", "'KFI738", "'43148023", "Shop")));

        assertEquals(1, rows.size());
        assertEquals("7405252094", rows.get(0).getTransactionReferenceId());
        assertEquals("KFI738", rows.get(0).getMid());
        assertEquals("43148023", rows.get(0).getTid());
        assertEquals(0, new BigDecimal("500").compareTo(rows.get(0).getAmount()));
    }

    @Test
    void excelUpload_dropsInvisibleCharactersAtTheEnds() throws Exception {
        List<VendorTransactions> rows = new ExcelParser()
                .parse(new ByteArrayInputStream(sheetWith(" 7405252094", "KFI738​", " 43148023 ", "Shop")));

        assertEquals("7405252094", rows.get(0).getTransactionReferenceId());
        assertEquals("KFI738", rows.get(0).getMid());
        assertEquals("43148023", rows.get(0).getTid());
    }

    @Test
    void excelUpload_leavesCleanValuesAndInnerCharactersAsTheyAre() throws Exception {
        List<VendorTransactions> rows = new ExcelParser()
                .parse(new ByteArrayInputStream(sheetWith("7405252094", "KFI738", "43148023", "D'Souza & Sons")));

        assertEquals("7405252094", rows.get(0).getTransactionReferenceId());
        assertEquals("KFI738", rows.get(0).getMid());
        assertEquals("D'Souza & Sons", rows.get(0).getMerchant());
    }
}
