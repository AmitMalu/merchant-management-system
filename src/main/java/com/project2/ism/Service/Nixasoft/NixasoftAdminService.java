package com.project2.ism.Service.Nixasoft;

import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Model.Payout.VendorBeneficiary.Status;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.PayoutTransactionRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What an admin can see and do about Nixasoft: our balance there, and the registered bank accounts. */
@Service
public class NixasoftAdminService {

    private static final Set<Status> WAITING =
            EnumSet.of(Status.NOT_SENT, Status.SENDING, Status.UNKNOWN, Status.PENDING);

    public record Overview(boolean setUp, long active, long waiting, long failed, long banksWithoutContact) {
    }

    /** fetched false = the balances are unknown; message says why. */
    public record Balance(boolean fetched, String message, BigDecimal main, BigDecimal upi, BigDecimal pg,
                          BigDecimal lock) {
    }

    public record Row(Long id, String accountName, String accountType, String holderName, String bankName,
                      String accountNumber, String ifscCode, String email, String mobileNumber, String beneCode,
                      String status, String vendorStatus, String message, LocalDateTime updatedAt,
                      LocalDateTime nextCheckAt, LocalDateTime activatedAt) {
    }

    public record PendingPayout(Long id, String accountName, String accountType, String reference,
                                BigDecimal amount, String beneficiaryName, String accountNumber, String bankName,
                                String message, LocalDateTime createdAt) {
    }

    private final NixasoftClient client;
    private final PayoutTransactionRepository payouts;
    private final VendorBeneficiaryRepository beneficiaries;
    private final PayoutBankRepository banks;
    private final MerchantRepository merchants;
    private final FranchiseRepository franchises;

    /** 0 = Nixasoft is not set up. */
    @Value("${nixasoft.vendor.id:0}")
    private long vendorId;

    public NixasoftAdminService(NixasoftClient client, VendorBeneficiaryRepository beneficiaries,
                                PayoutBankRepository banks, MerchantRepository merchants,
                                FranchiseRepository franchises, PayoutTransactionRepository payouts) {
        this.client = client;
        this.payouts = payouts;
        this.beneficiaries = beneficiaries;
        this.banks = banks;
        this.merchants = merchants;
        this.franchises = franchises;
    }

    void setVendorId(long vendorId) {
        this.vendorId = vendorId;
    }

    public Overview overview() {
        Map<Status, Long> counts = new EnumMap<>(Status.class);
        if (vendorId > 0) {
            for (Object[] row : beneficiaries.countByStatus(vendorId)) {
                counts.put((Status) row[0], (Long) row[1]);
            }
        }
        long waiting = WAITING.stream().mapToLong(s -> counts.getOrDefault(s, 0L)).sum();
        return new Overview(vendorId > 0, counts.getOrDefault(Status.ACTIVE, 0L), waiting,
                counts.getOrDefault(Status.FAILED, 0L), beneficiaries.countBanksWithoutContact());
    }

    public Balance balance() {
        if (vendorId <= 0) {
            return unknown("Nixasoft is not set up yet.");
        }
        NixasoftReply reply = client.getBalance(vendorId);
        if (!reply.answered() || reply.httpStatus() >= 300 || !"TXN".equalsIgnoreCase(reply.statusCode())) {
            return unknown(reply.message() != null ? reply.message() : "Nixasoft did not give the balance.");
        }
        // the spaces in these names are Nixasoft's
        return new Balance(true, reply.message(), reply.amount("Main Balance"), reply.amount("Upi Balance"),
                reply.amount("Pg Balance"), reply.amount("Lock Balance"));
    }

    private static Balance unknown(String message) {
        return new Balance(false, message, null, null, null, null);
    }

    /** filter: ACTIVE, WAITING, FAILED; anything else lists all. The last changed come first. */
    public Page<Row> list(String filter, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id")));
        if (vendorId <= 0) {
            return Page.empty(pageRequest);
        }
        Set<Status> statuses = "ACTIVE".equalsIgnoreCase(filter) ? EnumSet.of(Status.ACTIVE)
                : "WAITING".equalsIgnoreCase(filter) ? WAITING
                : "FAILED".equalsIgnoreCase(filter) ? EnumSet.of(Status.FAILED)
                : EnumSet.allOf(Status.class);
        Page<VendorBeneficiary> found = beneficiaries.findByVendorIdAndStatusIn(vendorId, statuses, pageRequest);

        Map<Long, PayoutBanks> bankById = banks.findAllById(
                        found.stream().map(VendorBeneficiary::getPayoutBankId).toList())
                .stream().collect(Collectors.toMap(PayoutBanks::getId, Function.identity()));
        Map<Long, String> merchantNames = new HashMap<>();
        merchants.findAllById(ids(bankById.values(), "MERCHANT"))
                .forEach(m -> merchantNames.put(m.getId(), m.getBusinessName()));
        Map<Long, String> franchiseNames = new HashMap<>();
        franchises.findAllById(ids(bankById.values(), "FRANCHISE"))
                .forEach(f -> franchiseNames.put(f.getId(), f.getFranchiseName()));

        return found.map(row -> row(row, bankById.get(row.getPayoutBankId()), merchantNames, franchiseNames));
    }

    /** Payouts sent to Nixasoft that have no final result yet, the oldest first. */
    public Page<PendingPayout> pendingPayouts(int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));
        if (vendorId <= 0) {
            return Page.empty(pageRequest);
        }
        Page<PayoutTransaction> found = payouts.findByVendorIdAndStatus(vendorId,
                PayoutTransaction.PayoutStatus.PENDING, pageRequest);

        Map<Long, String> merchantNames = new HashMap<>();
        merchants.findAllById(initiators(found.getContent(), "MERCHANT"))
                .forEach(m -> merchantNames.put(m.getId(), m.getBusinessName()));
        Map<Long, String> franchiseNames = new HashMap<>();
        franchises.findAllById(initiators(found.getContent(), "FRANCHISE"))
                .forEach(f -> franchiseNames.put(f.getId(), f.getFranchiseName()));

        return found.map(txn -> {
            String type = txn.getInitiatorType() == null ? null : txn.getInitiatorType().toUpperCase();
            return new PendingPayout(txn.getId(),
                    ("FRANCHISE".equals(type) ? franchiseNames : merchantNames).get(txn.getInitiatorId()), type,
                    txn.getMerchantRefId(), txn.getAmount(), txn.getBeneficiaryName(),
                    lastFour(txn.getBeneficiaryAccountNumber()), txn.getBeneficiaryBankName(),
                    txn.getResponseMessage(), txn.getCreatedAt());
        });
    }

    private static List<Long> initiators(List<PayoutTransaction> list, String type) {
        return list.stream().filter(t -> type.equalsIgnoreCase(t.getInitiatorType()))
                .map(PayoutTransaction::getInitiatorId).distinct().toList();
    }

    private static List<Long> ids(Collection<PayoutBanks> list, String type) {
        return list.stream().filter(b -> type.equalsIgnoreCase(b.getCustomerType()))
                .map(PayoutBanks::getCustomerId).distinct().toList();
    }

    private static Row row(VendorBeneficiary v, PayoutBanks bank, Map<Long, String> merchantNames,
                           Map<Long, String> franchiseNames) {
        String type = bank == null ? null : bank.getCustomerType().toUpperCase();
        String name = bank == null ? null
                : ("FRANCHISE".equals(type) ? franchiseNames : merchantNames).get(bank.getCustomerId());
        return new Row(v.getId(), name, type,
                bank == null ? null : bank.getHolderName(),
                bank == null ? null : bank.getBankName(),
                bank == null ? null : lastFour(bank.getAccountNumber()),
                bank == null ? null : bank.getIfscCode(),
                v.getEmail() != null ? v.getEmail() : bank == null ? null : bank.getEmail(),
                v.getMobileNumber() != null ? v.getMobileNumber() : bank == null ? null : bank.getMobileNumber(),
                v.getBeneCode(), v.getStatus().name(), v.getVendorStatus(), v.getMessage(), v.getUpdatedAt(),
                v.getStatus() == Status.ACTIVE || v.getStatus() == Status.FAILED ? null : v.getNextCheckAt(),
                v.getActivatedAt());
    }

    private static String lastFour(String account) {
        return account == null || account.length() <= 4 ? account
                : "XXXX" + account.substring(account.length() - 4);
    }

    /**
     * A refused one is sent again; a waiting one is asked about now. The background job does the call within a
     * minute. Returns what will happen.
     */
    @Transactional
    public String checkAgain(Long id) {
        if (vendorId > 0) {
            LocalDateTime now = LocalDateTime.now();
            if (beneficiaries.tryAgain(id, vendorId, Status.FAILED, Status.NOT_SENT, now) > 0) {
                return "It will be sent to Nixasoft again within a minute.";
            }
            if (beneficiaries.checkNow(id, vendorId,
                    EnumSet.of(Status.NOT_SENT, Status.UNKNOWN, Status.PENDING), now) > 0) {
                return "It will be checked with Nixasoft within a minute.";
            }
        }
        throw new IllegalArgumentException("There is nothing to check for this account.");
    }
}
