package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.SettingsRequest;
import com.project2.ism.DTO.Invoice.InvoiceDtos.SettingsView;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Invoice.InvoiceSettings;
import com.project2.ism.Model.Taxes;
import com.project2.ism.Repository.InvoiceSettingsRepository;
import com.project2.ism.Repository.TaxesRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Our company's details for invoices, and the GST rate (the one saved in Tax settings, 18% when none is saved). */
@Service
public class InvoiceSettingsService {

    static final Pattern GSTIN = Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][A-Z0-9]Z[A-Z0-9]");
    private static final Pattern SAC = Pattern.compile("[0-9]{4,8}");
    /** A GST invoice number may have 16 characters at most: prefix + "/26-27/" + six digits. */
    private static final Pattern PREFIX = Pattern.compile("[A-Z0-9]{1,3}");
    private static final BigDecimal DEFAULT_RATE = new BigDecimal("18");

    private final InvoiceSettingsRepository repository;
    private final TaxesRepository taxesRepository;

    public InvoiceSettingsService(InvoiceSettingsRepository repository, TaxesRepository taxesRepository) {
        this.repository = repository;
        this.taxesRepository = taxesRepository;
    }

    /** The saved details, or the company's letterhead details until someone saves. Reading saves nothing. */
    public InvoiceSettings current() {
        return repository.findById(InvoiceSettings.ID).orElseGet(() -> {
            InvoiceSettings s = new InvoiceSettings();
            s.setLegalName("SMARTCREDIT SOLUTIONS PRIVATE LIMITED");
            s.setAddress("Room No. 709, 7th Floor, Poddar Court, Gate No. 2, 18 Rabindra Sarani, "
                    + "Kolkata - 700001, West Bengal");
            s.setGstin("");
            // 997158: financial transaction processing services, which is what these charges are. Editable.
            s.setSacCode("997158");
            s.setNumberPrefix("UP");
            return s;
        });
    }

    public BigDecimal gstRate() {
        return taxesRepository.findAll().stream().findFirst()
                .map(Taxes::getGst)
                .filter(rate -> rate.signum() > 0)
                .orElse(DEFAULT_RATE);
    }

    public List<String> missing(InvoiceSettings s) {
        List<String> missing = new ArrayList<>();
        if (isBlank(s.getLegalName())) {
            missing.add("Company legal name");
        }
        if (isBlank(s.getAddress())) {
            missing.add("Company address");
        }
        if (isBlank(s.getGstin())) {
            missing.add("Company GSTIN");
        }
        if (isBlank(s.getSacCode())) {
            missing.add("SAC code");
        }
        return missing;
    }

    public SettingsView view() {
        InvoiceSettings s = current();
        List<String> missing = missing(s);
        return new SettingsView(s.getLegalName(), s.getAddress(), s.getGstin(), s.getSacCode(), s.getNumberPrefix(),
                gstRate(), missing.isEmpty(), missing, s.getLogo());
    }

    /** GSTIN and SAC may be left empty for now; what is filled in must be well formed. */
    @Transactional
    public SettingsView save(SettingsRequest request, String by) {
        String name = trim(request.legalName());
        String address = trim(request.address());
        String gstin = trim(request.gstin()).toUpperCase(Locale.ROOT);
        String sac = trim(request.sacCode());
        String prefix = trim(request.numberPrefix()).toUpperCase(Locale.ROOT);

        List<String> errors = new ArrayList<>();
        if (name.isEmpty() || name.length() > 200) {
            errors.add("Enter the company legal name (200 characters at most).");
        }
        if (address.isEmpty() || address.length() > 500) {
            errors.add("Enter the company address (500 characters at most).");
        }
        if (!gstin.isEmpty() && !GSTIN.matcher(gstin).matches()) {
            errors.add("The GSTIN is not in the right format (15 characters, for example 19ABCDE1234F1Z5).");
        }
        if (!sac.isEmpty() && !SAC.matcher(sac).matches()) {
            errors.add("The SAC code is 4 to 8 digits.");
        }
        if (!PREFIX.matcher(prefix).matches()) {
            errors.add("The invoice number prefix is 1 to 3 letters or digits.");
        } else if (prefix.equals("CN") || prefix.equals("DN")) {
            errors.add("CN and DN are used for credit and debit notes: choose another prefix.");
        }
        if (!errors.isEmpty()) {
            throw InvoiceApiException.validation(errors);
        }

        String logo = request.logo() == null || request.logo().isEmpty() ? null : InvoiceLogo.normalise(request.logo());

        InvoiceSettings s = current();
        if (request.logo() != null) {
            s.setLogo(logo);
        }
        s.setLegalName(name);
        s.setAddress(address);
        s.setGstin(gstin);
        s.setSacCode(sac);
        s.setNumberPrefix(prefix);
        s.setUpdatedBy(by);
        s.setUpdatedAt(LocalDateTime.now());
        repository.save(s);
        return view();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
