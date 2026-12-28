package com.project2.ism.Service.Nixasoft;

import com.project2.ism.DTO.PayoutDTO.PayoutRequest;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import com.project2.ism.Service.PayoutService;
import com.project2.ism.Service.PayoutVendorAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Nixasoft as a payout vendor. It pays only a beneficiary that is ACTIVE there.
 *
 * What their answer means for the money:
 *   never reached them                      -> NOT_PROCESSED (safe to try again, refunded if every try fails)
 *   a documented refusal (400/401/403/422)  -> FAILED, refunded
 *   accepted                                -> PENDING, settled later by the status check
 *   anything else, including a timeout      -> UNKNOWN or PENDING: the money stays held, nothing is refunded
 */
@Component
public class NixasoftPayoutAdapter implements PayoutVendorAdapter {

    private static final Logger log = LoggerFactory.getLogger(NixasoftPayoutAdapter.class);

    /** Shown to the merchant. Their words can be about our own Nixasoft account, so they stay in the log. */
    static final String NOT_DONE = "Payout could not be processed. Please try again later.";

    private static final Set<String> MODES = Set.of("IMPS", "NEFT", "RTGS");

    private final NixasoftClient client;
    private final VendorBeneficiaryRepository beneficiaries;
    private final PayoutBankRepository banks;

    /** 0 = Nixasoft is not set up. */
    @Value("${nixasoft.vendor.id:0}")
    private long vendorId;

    @Value("${nixasoft.max-amount:200000}")
    private BigDecimal maxAmount = new BigDecimal("200000");

    public NixasoftPayoutAdapter(NixasoftClient client, VendorBeneficiaryRepository beneficiaries,
                                 PayoutBankRepository banks) {
        this.client = client;
        this.beneficiaries = beneficiaries;
        this.banks = banks;
    }

    void setVendorId(long vendorId) {
        this.vendorId = vendorId;
    }

    @Override
    public String code() {
        return "NIXASOFT";
    }

    @Override
    public boolean supports(Long id) {
        return vendorId > 0 && id != null && id == vendorId;
    }

    @Override
    public BigDecimal maxAmount() {
        return vendorId > 0 ? maxAmount : null;
    }

    @Override
    public boolean supportsStatusCheck() {
        return true;
    }

    @Override
    public String cannotPay(PayoutRequest request) {
        if (vendorId <= 0) {
            return "Nixasoft is not set up";
        }
        if (mode(request) == null) {
            return "Nixasoft takes IMPS, NEFT and RTGS only";
        }
        return activeBeneficiary(request) == null ? "the beneficiary is not active at Nixasoft yet" : null;
    }

    @Override
    public AttemptResult submit(Long id, PayoutRequest request, BigDecimal charges) {
        VendorBeneficiary beneficiary = activeBeneficiary(request);
        PayoutBanks bank = beneficiary == null ? null : banks.findById(beneficiary.getPayoutBankId()).orElse(null);
        if (bank == null || mode(request) == null) {
            // nothing was sent, so this is a clear failure
            return new AttemptResult(Outcome.FAILED, null, null, NOT_DONE, "NOT_SENT", null);
        }

        NixasoftReply reply = client.initiatePayout(id, new NixasoftClient.Payout(
                beneficiary.getBeneCode(), request.getMerchantRefId(), request.getAmount(),
                beneficiary.getMobileNumber(), PayoutService.sanitizeBeneficiaryName(bank.getHolderName()),
                bank.getAccountNumber(), bank.getIfscCode().toUpperCase(), bank.getBankName(),
                mode(request), beneficiary.getEmail(), "Payout"));
        return result(reply, request.getMerchantRefId());
    }

    AttemptResult result(NixasoftReply reply, String reference) {
        if (reply.kind() == NixasoftReply.Kind.NOT_SENT) {
            return new AttemptResult(Outcome.NOT_PROCESSED, null, null, NOT_DONE, "NOT_SENT", null);
        }
        if (!reply.answered()) {
            return AttemptResult.unknown(reply.message());
        }

        String code = reply.statusCode();
        String http = "HTTP " + reply.httpStatus();
        boolean ok = reply.httpStatus() < 300
                && ("TXP".equalsIgnoreCase(code) || "TXN".equalsIgnoreCase(code));
        if (ok) {
            String status = reply.dataField("status");
            Outcome outcome = "SUCCESS".equalsIgnoreCase(status) ? Outcome.SUCCESS
                    : "FAILED".equalsIgnoreCase(status) ? Outcome.FAILED : Outcome.PENDING;
            return new AttemptResult(outcome, reply.dataField("apiTxnId"), reply.dataField("utr"),
                    outcome == Outcome.FAILED ? NOT_DONE : reply.message(), code, charge(reply));
        }

        log.warn("Nixasoft did not accept the payout | ref={} | {} | statuscode={} | message={}",
                reference, http, code, reply.message());
        if ("ERR".equalsIgnoreCase(code) && isRefusal(reply)) {
            return new AttemptResult(Outcome.FAILED, null, null, NOT_DONE, http, null);
        }
        return AttemptResult.unknown(reply.message());
    }

    private static boolean isRefusal(NixasoftReply reply) {
        int http = reply.httpStatus();
        if (http != 400 && http != 401 && http != 403 && http != 422) {
            return false;
        }
        // "duplicate requestId" means they already have this payout: ask for its status instead of refunding
        String message = reply.message();
        return message == null || !message.toLowerCase().contains("duplicate");
    }

    private static BigDecimal charge(NixasoftReply reply) {
        String value = reply.dataField("charge");
        try {
            return value == null ? null : new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String mode(PayoutRequest request) {
        String mode = request.getPaymentMode() == null ? "" : request.getPaymentMode().trim().toUpperCase();
        return MODES.contains(mode) ? mode : null;
    }

    private VendorBeneficiary activeBeneficiary(PayoutRequest request) {
        if (request.getInitiatorId() == null || request.getBeneficiaryAccountNumber() == null
                || request.getBeneficiaryIFSC() == null) {
            return null;
        }
        return beneficiaries.findForAccount(vendorId, VendorBeneficiary.Status.ACTIVE, request.getInitiatorType(),
                        request.getInitiatorId(), request.getBeneficiaryAccountNumber(), request.getBeneficiaryIFSC())
                .stream().findFirst().orElse(null);
    }
}
