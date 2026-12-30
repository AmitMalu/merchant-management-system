package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Invoice.TdsRecord;
import com.project2.ism.Model.Taxes;
import com.project2.ism.Repository.TaxesRepository;
import com.project2.ism.Repository.TdsRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Pattern;

/**
 * TDS on franchise commission (Income-tax Act 2025, section 393(1); section 194H before April 2026).
 *
 * Nothing is due while a franchise's commission of the financial year is 20,000 or less. Once it is more, TDS is due on
 * the whole amount: the month that crosses the limit carries the earlier months too. Without a PAN the rate is 20%.
 *
 * This is a register: it works out what is due and keeps what the admin recorded. It never touches a wallet.
 */
@Service
public class TdsService {

    private static final Logger log = LoggerFactory.getLogger(TdsService.class);

    static final BigDecimal LIMIT = new BigDecimal("20000");
    static final BigDecimal DEFAULT_RATE = new BigDecimal("2");
    static final BigDecimal NO_PAN_RATE = new BigDecimal("20");
    private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");

    public record Certificate(Resource file, String fileName) {
    }

    private final TdsRecordRepository records;
    private final TaxesRepository taxes;
    private final TdsCertificateStore store;

    public TdsService(TdsRecordRepository records, TaxesRepository taxes, TdsCertificateStore store) {
        this.records = records;
        this.taxes = taxes;
        this.store = store;
    }

    LocalDate today() {
        return LocalDate.now();
    }

    /** The rate set in Taxes Manage (the one the franchise tax report uses), or 2%. */
    BigDecimal rate() {
        return taxes.findAll().stream().findFirst()
                .map(Taxes::getTds)
                .filter(r -> r != null && r.signum() > 0)
                .orElse(DEFAULT_RATE);
    }

    /** year = the calendar year the financial year starts in (2026 for April 2026 to March 2027). */
    @Transactional(readOnly = true)
    public TdsRegister register(int year) {
        if (year < 2000 || year > 2100) {
            throw InvoiceApiException.badRequest("Choose the financial year.");
        }
        YearMonth first = YearMonth.of(year, 4);
        BigDecimal rate = rate();

        // franchise -> month -> commission
        Map<Long, SortedMap<YearMonth, BigDecimal>> commission = new LinkedHashMap<>();
        for (Object[] r : records.monthlyCommission(first.atDay(1).atStartOfDay(),
                first.plusMonths(12).atDay(1).atStartOfDay())) {
            commission.computeIfAbsent((Long) r[0], k -> new TreeMap<>())
                    .put(YearMonth.of(((Number) r[1]).intValue(), ((Number) r[2]).intValue()), money(r[3]));
        }

        List<String> periods = new ArrayList<>();
        for (int m = 0; m < 12; m++) {
            periods.add(first.plusMonths(m).toString());
        }
        Map<String, TdsRecord> saved = new HashMap<>();
        records.findByPeriodIn(periods).forEach(r -> saved.put(r.getFranchiseId() + ":" + r.getPeriod(), r));

        Map<Long, Object[]> franchises = new HashMap<>();
        if (!commission.isEmpty()) {
            records.franchises(commission.keySet()).forEach(f -> franchises.put((Long) f[0], f));
        }

        List<TdsRow> rows = new ArrayList<>();
        YearMonth now = YearMonth.from(today());
        commission.forEach((franchiseId, months) -> {
            Object[] f = franchises.get(franchiseId);
            String name = f == null ? "Franchise #" + franchiseId : (String) f[1];
            String pan = pan(f == null ? null : (String) f[2]);
            BigDecimal applied = pan == null ? NO_PAN_RATE : rate;
            BigDecimal yearTotal = months.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal before = BigDecimal.ZERO;
            for (Map.Entry<YearMonth, BigDecimal> month : months.entrySet()) {
                BigDecimal after = before.add(month.getValue());
                BigDecimal due = taxOn(after, applied).subtract(taxOn(before, applied));
                TdsRecord record = saved.get(franchiseId + ":" + month.getKey());
                String status;
                if (record != null) {
                    status = record.getCertificateNumber() == null ? "DEDUCTED" : "CERTIFICATE";
                } else if (due.signum() > 0) {
                    status = "PENDING";
                } else {
                    status = yearTotal.compareTo(LIMIT) > 0 ? "INCLUDED_LATER" : "BELOW_LIMIT";
                }
                rows.add(new TdsRow(franchiseId, name, pan, month.getKey().toString(), month.getValue(), money(after),
                        applied, money(due), status, record == null ? null : record.getTdsAmount(),
                        record == null ? null : record.getDeductedOn(), record == null ? null : record.getReference(),
                        record == null ? null : record.getCertificateNumber(),
                        record != null && record.getCertificatePath() != null, month.getKey().isBefore(now)));
                before = after;
            }
        });
        rows.sort(Comparator.comparing(TdsRow::period).reversed().thenComparing(TdsRow::franchiseName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return new TdsRegister(year, InvoiceService.financialYear(first.atDay(1)), rate, LIMIT, rows);
    }

    @Transactional
    public void markDeducted(Long franchiseId, String period, TdsDeductRequest request, String by) {
        YearMonth month = month(period);
        if (!month.isBefore(YearMonth.from(today()))) {
            throw InvoiceApiException.badRequest("The month is not over yet: its commission is not final.");
        }
        LocalDate on = request == null || request.deductedOn() == null ? today() : request.deductedOn();
        if (on.isAfter(today())) {
            throw InvoiceApiException.badRequest("The deduction date cannot be in the future.");
        }
        String reference = request == null || request.reference() == null ? "" : request.reference().trim();
        if (reference.length() > 100) {
            throw InvoiceApiException.badRequest("The reference can be at most 100 characters.");
        }
        int year = month.getMonthValue() >= 4 ? month.getYear() : month.getYear() - 1;
        TdsRow row = register(year).rows().stream()
                .filter(r -> r.franchiseId().equals(franchiseId) && r.period().equals(month.toString()))
                .findFirst()
                .orElseThrow(() -> InvoiceApiException.notFound("No commission for this franchise in that month."));
        if (!"PENDING".equals(row.status())) {
            throw InvoiceApiException.conflict("There is no pending TDS for this franchise in that month.");
        }
        TdsRecord record = new TdsRecord();
        record.setFranchiseId(franchiseId);
        record.setPeriod(month.toString());
        record.setCommission(row.commission());
        record.setRate(row.rate());
        record.setTdsAmount(row.tdsDue());
        record.setDeductedOn(on);
        record.setReference(reference.isEmpty() ? null : reference);
        record.setMarkedBy(by);
        record.setMarkedAt(LocalDateTime.now());
        records.save(record);
        log.info("TDS recorded as deducted by {} | franchise={} | {} | amount={}", by, franchiseId, month,
                row.tdsDue());
    }

    /** Takes back a "deducted" mark made by mistake. Not once a certificate is recorded. */
    @Transactional
    public void undo(Long franchiseId, String period, String by) {
        TdsRecord record = record(franchiseId, period);
        if (record.getCertificateNumber() != null) {
            throw InvoiceApiException.conflict("A certificate is recorded: this entry cannot be undone.");
        }
        records.delete(record);
        log.info("TDS deducted mark removed by {} | franchise={} | {} | amount={}", by, franchiseId, period,
                record.getTdsAmount());
    }

    /** Records the certificate (Form 131, earlier 16A). The PDF is optional; sending it again replaces it. */
    @Transactional
    public void certificate(Long franchiseId, String period, String number, MultipartFile file, String by) {
        TdsRecord record = record(franchiseId, period);
        String value = number == null ? "" : number.trim();
        if (value.isEmpty() || value.length() > 40) {
            throw InvoiceApiException.badRequest("Enter the certificate number (at most 40 characters).");
        }
        record.setCertificateNumber(value);
        if (file != null && !file.isEmpty()) {
            record.setCertificatePath(store.save(franchiseId, file));
        }
        record.setCertificateBy(by);
        record.setCertificateAt(LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public Certificate download(Long franchiseId, String period) {
        TdsRecord record = record(franchiseId, period);
        if (record.getCertificatePath() == null) {
            throw InvoiceApiException.notFound("No certificate file was attached.");
        }
        return new Certificate(store.load(record.getCertificatePath()),
                "tds-certificate-" + franchiseId + "-" + record.getPeriod() + ".pdf");
    }

    private TdsRecord record(Long franchiseId, String period) {
        return records.findByFranchiseIdAndPeriod(franchiseId, month(period).toString())
                .orElseThrow(() -> InvoiceApiException.notFound("This TDS entry is not marked as deducted."));
    }

    private static BigDecimal taxOn(BigDecimal commissionSoFar, BigDecimal rate) {
        return commissionSoFar.compareTo(LIMIT) > 0
                ? commissionSoFar.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
    }

    /** The PAN when it looks like one, otherwise null. */
    private static String pan(String value) {
        String pan = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return PAN.matcher(pan).matches() ? pan : null;
    }

    private static YearMonth month(String period) {
        try {
            return YearMonth.parse(period == null ? "" : period.trim());
        } catch (DateTimeException e) {
            throw InvoiceApiException.badRequest("Choose the month.");
        }
    }

    private static BigDecimal money(Object value) {
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP);
    }
}
