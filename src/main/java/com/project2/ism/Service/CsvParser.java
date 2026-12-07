package com.project2.ism.Service;

import com.project2.ism.Model.VendorTransactions;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class CsvParser {

    // Re-use SAME date patterns as ExcelParser
    private static final DateTimeFormatter[] DATE_PATTERNS = ExcelParser.DATE_PATTERNS;

    public List<VendorTransactions> parse(InputStream in) {
        List<VendorTransactions> list = new ArrayList<>();

        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {

            String headerLine = br.readLine();
            if (headerLine == null) {
                throw new IllegalArgumentException("CSV file is empty");
            }

            // split headers (a vendor file can wrap every value in "quotes"; a UTF-8 byte order mark can sit before the first name)
            String[] headers = splitLine(headerLine);

            // map header -> column index
            Map<String, Integer> colIndex = new HashMap<>();
            for (int i = 0; i < headers.length; i++) {
                colIndex.put(headerName(headers[i]), i);
            }

            String line;
            int rowNum = 1;

            while ((line = readRecord(br)) != null) {
                rowNum++;

                if (line.trim().isEmpty()) continue;

                String[] cols = splitLine(line);

                try {
                    VendorTransactions t = mapRow(cols, colIndex);
                    if (!isTransactionEmpty(t)) list.add(t);

                } catch (Exception e) {
                    throw new RuntimeException("Error parsing CSV row " + rowNum + ": " + e.getMessage(), e);
                }
            }

        } catch (IOException e) {
            throw new RuntimeException("Failed to read CSV file: " + e.getMessage(), e);
        }

        return list;
    }

    /** The next record. A quoted value can contain a line break, so keep reading until the quotes are closed. */
    private static String readRecord(BufferedReader br) throws IOException {
        String line = br.readLine();
        if (line == null) return null;
        StringBuilder record = new StringBuilder(line);
        while (quoteCount(record) % 2 != 0) {
            String next = br.readLine();
            if (next == null) break;
            record.append('\n').append(next);
        }
        return record.toString();
    }

    private static int quoteCount(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '"') n++;
        }
        return n;
    }

    /**
     * Splits one CSV record on commas. A value that starts with a double quote runs to the closing quote, so it can
     * hold commas, and "" inside it is one quote. A quote in the middle of an unquoted value is kept as it is.
     * A file without any quotes splits exactly as before.
     */
    static String[] splitLine(String line) {
        List<String> out = new ArrayList<>();
        int i = 0;
        int n = line.length();
        while (true) {
            StringBuilder field = new StringBuilder();
            if (i < n && line.charAt(i) == '"') {
                i++;
                while (i < n) {
                    char c = line.charAt(i);
                    if (c == '"') {
                        if (i + 1 < n && line.charAt(i + 1) == '"') {
                            field.append('"');
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    field.append(c);
                    i++;
                }
                // anything between the closing quote and the next comma stays with the value
                while (i < n && line.charAt(i) != ',') {
                    field.append(line.charAt(i));
                    i++;
                }
            } else {
                while (i < n && line.charAt(i) != ',') {
                    field.append(line.charAt(i));
                    i++;
                }
            }
            out.add(field.toString());
            if (i >= n) break;
            i++; // the comma
        }
        return out.toArray(new String[0]);
    }

    private static String headerName(String raw) {
        return raw.replace("﻿", "").trim();
    }

    private VendorTransactions mapRow(String[] cols, Map<String, Integer> colIndex) {

        VendorTransactions t = new VendorTransactions();

        // Transaction ID
        t.setTransactionReferenceId(get(cols, colIndex, "Transaction ID"));

        // Date
        t.setDate(parseDate(get(cols, colIndex, "Date")));

        // Amount
        t.setAmount(parseBig(get(cols, colIndex, "Amount")));

        //TIP Amount
        t.setTip(parseBig(get(cols, colIndex, "TIP Amount")));

        // Approval Code
        t.setAuthCode(get(cols, colIndex, "Approval Code"));

        // Batch Number
        t.setBatchNumber(get(cols, colIndex, "Batch No"));

        // Card Network
        t.setBrandType(get(cols, colIndex, "Card Network"));

        // Payment Mode
        t.setCard(get(cols, colIndex, "Payment Mode"));

        // Card Color
        t.setCardClassification(get(cols, colIndex, "Card Colour"));

        // Customer Payment Mode ID
        t.setCardLastFourDigit(get(cols, colIndex, "Customer Payment Mode ID"));

        // Card Type
        t.setCardType(get(cols, colIndex, "Card Type"));

        // Card Issuer
        t.setIssuingBank(get(cols, colIndex, "Card Issuer"));

        // Store Name
        t.setMerchant(get(cols, colIndex, "Store Name"));

        // MID
        t.setMid(get(cols, colIndex, "MID"));

        // TID
        t.setTid(get(cols, colIndex, "TID"));

        // City
        t.setTidLocation(get(cols, colIndex, "City"));

        // Hardware ID
        t.setDeviceSerial(get(cols, colIndex, "Hardware ID"));

        // Device Model
        t.setDxMode(get(cols, colIndex, "Device Model"));

        // Acquirer
        t.setAcquiringBank(get(cols, colIndex, "Acquirer"));

        // Invoice
        t.setInvoiceNumber(get(cols, colIndex, "Invoice"));

        // Settlement Date
        t.setRef(get(cols, colIndex, "Settlement Date"));

        // RRN
        t.setRrn(get(cols, colIndex, "RRN"));

        // Batch Status
        t.setStatus(get(cols, colIndex, "Batch Status"));

        // Type
        t.setTxnType(get(cols, colIndex, "Type"));

        // TIP Amount
        t.setTip(parseBig(get(cols, colIndex, "TIP Amount")));

        // Customer Name
        t.setUsername(get(cols, colIndex, "Name"));

        return t;
    }

//    private VendorTransactions mapRow(String[] cols, Map<String, Integer> colIndex) {
//        VendorTransactions t = new VendorTransactions();
//
//        t.setTransactionReferenceId(get(cols, colIndex, "ID"));
//        t.setDate(parseDate(get(cols, colIndex, "Date")));
//        t.setMobile(get(cols, colIndex, "Mobile"));
//        t.setEmail(get(cols, colIndex, "Email"));
//        t.setConsumer(get(cols, colIndex, "Consumer"));
//        t.setUsername(get(cols, colIndex, "Username"));
//        t.setType(get(cols, colIndex, "Type"));
//        t.setMode(get(cols, colIndex, "Mode"));
//        t.setAmount(parseBig(get(cols, colIndex, "Amount")));
//        t.setTip(parseBig(get(cols, colIndex, "Tip")));
//        t.setCashAtPos(parseBig(get(cols, colIndex, "Cash at POS")));
//        t.setTxnType(get(cols, colIndex, "Txn Type"));
//        t.setAuthCode(get(cols, colIndex, "Auth Code"));
//        t.setCard(get(cols, colIndex, "Card"));
//        t.setIssuingBank(get(cols, colIndex, "Issuing Bank"));
//        t.setCardType(get(cols, colIndex, "Card Type"));
//        t.setBrandType(get(cols, colIndex, "Brand Type"));
//        t.setCardClassification(get(cols, colIndex, "Card Classification"));
//        t.setCardTxnType(get(cols, colIndex, "Card Txn Type"));
//        t.setRrn(get(cols, colIndex, "RRN"));
//        t.setInvoiceNumber(get(cols, colIndex, "Invoice#"));
//        t.setDeviceSerial(get(cols, colIndex, "Device Serial"));
//        t.setMerchant(get(cols, colIndex, "Merchant"));
//        t.setCategory(get(cols, colIndex, "Category"));
//        t.setStatus(get(cols, colIndex, "Status"));
//        t.setSettledOn(parseDate(get(cols, colIndex, "Settled On")));
//        t.setLabels(get(cols, colIndex, "Labels"));
//        t.setMid(get(cols, colIndex, "MID"));
//        t.setTid(get(cols, colIndex, "TID"));
//        t.setBatchNumber(get(cols, colIndex, "Batch#"));
//        t.setRef(get(cols, colIndex, "Ref#"));
//        t.setRef1(get(cols, colIndex, "Ref# 1"));
//        t.setRef2(get(cols, colIndex, "Ref# 2"));
//        t.setRef3(get(cols, colIndex, "Ref# 3"));
//        t.setRef4(get(cols, colIndex, "Ref# 4"));
//        t.setRef5(get(cols, colIndex, "Ref# 5"));
//        t.setRef6(get(cols, colIndex, "Ref# 6"));
//        t.setRef7(get(cols, colIndex, "Ref# 7"));
//        t.setOriginalTransactionId(get(cols, colIndex, "Original Transaction Id"));
//        t.setReceiptNo(get(cols, colIndex, "Receipt No"));
//        t.setErrorCode(get(cols, colIndex, "Error Code"));
//        t.setAdditionalInformation(get(cols, colIndex, "Additional Information"));
//        t.setPgErrorCode(get(cols, colIndex, "PG Error Code"));
//        t.setPgErrorMessage(get(cols, colIndex, "PG Error Message"));
//        t.setLatitude(get(cols, colIndex, "Latitude"));
//        t.setLongitude(get(cols, colIndex, "Longitude"));
//        t.setPayer(get(cols, colIndex, "Payer"));
//        t.setTidLocation(get(cols, colIndex, "TID Location"));
//        t.setDxMode(get(cols, colIndex, "DX Mode"));
//        t.setAcquiringBank(get(cols, colIndex, "Acquiring Bank"));
//        t.setIssuingBankAlt(get(cols, colIndex, "Issuing Bank.1"));
//
//        return t;
//    }

    private static String get(String[] cols, Map<String, Integer> idx, String key) {
        Integer i = idx.get(key);
        if (i == null || i >= cols.length) return "";
        return sanitize(cols[i]);
    }

    private static String sanitize(String v) {
        if (v == null) return null;

        // remove wrapping quotes 'value' or "value"
        v = v.trim()
                .replaceAll("^'+", "")   // remove leading '
                .replaceAll("'+$", "")   // remove trailing '
                .replaceAll("^\"+", "")  // remove leading "
                .replaceAll("\"+$", ""); // remove trailing "

        // remove stray invisible unicode whitespace
        v = v.replaceAll("\\p{C}", "").trim();

        return v;
    }


    private static BigDecimal parseBig(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return new BigDecimal(s.replace(",", ""));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid numeric value: '" + s + "'");
        }
    }

    private static LocalDateTime parseDate(String s) {
        if (s == null || s.isEmpty()) return null;

        s = s.trim();
        for (DateTimeFormatter f : DATE_PATTERNS) {
            try {
                return LocalDateTime.parse(s, f);
            } catch (Exception ignored) {}
        }
        throw new IllegalArgumentException("Invalid date format: '" + s + "'");
    }

    private static boolean isTransactionEmpty(VendorTransactions t) {
        return (t.getTransactionReferenceId() == null || t.getTransactionReferenceId().isEmpty())
                && t.getDate() == null
                && (t.getMobile() == null || t.getMobile().isEmpty())
                && t.getAmount() == null;
    }
}
