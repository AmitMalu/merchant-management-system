package com.project2.ism.Service.Nixasoft;

import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Model.Payout.VendorBeneficiary.Status;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import com.project2.ism.Service.PayoutService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers the saved banks with Nixasoft and follows each one until it is ACTIVE. No money moves here.
 *
 * Switched off until nixasoft.vendor.id is set to the id of the Nixasoft vendor. Once it is, every verified bank
 * that has the account holder's email and mobile is picked up, old and new alike. It runs on its own thread, so a
 * slow answer from Nixasoft never delays a merchant or the other scheduled jobs.
 */
@Service
public class NixasoftBeneficiaryService {

    private static final Logger log = LoggerFactory.getLogger(NixasoftBeneficiaryService.class);

    /** A registration that may have reached them is sent again this many times at the most. */
    static final int MAX_SENDS = 5;
    /** Minutes to wait before the next try. Nixasoft says activation takes 10 to 15 minutes. */
    private static final int[] WAIT_MINUTES = {2, 3, 5, 5, 15, 30, 60, 360};
    /** While nothing can be sent (credentials, connection), try again at least every 15 minutes. */
    private static final int NOT_SENT_LONGEST_STEP = 4;
    private static final int NEW_BANKS_PER_ROUND = 20;

    private final NixasoftClient client;
    private final VendorBeneficiaryRepository repository;
    private final PayoutBankRepository bankRepository;

    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "nixasoft-beneficiary");
        thread.setDaemon(true);
        return thread;
    });

    /** 0 = Nixasoft is not set up: do nothing. */
    @Value("${nixasoft.vendor.id:0}")
    private long vendorId;

    public NixasoftBeneficiaryService(NixasoftClient client, VendorBeneficiaryRepository repository,
                                      PayoutBankRepository bankRepository) {
        this.client = client;
        this.repository = repository;
        this.bankRepository = bankRepository;
    }

    void setVendorId(long vendorId) {
        this.vendorId = vendorId;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    void tick() {
        if (vendorId <= 0 || !running.compareAndSet(false, true)) {
            return;
        }
        worker.execute(() -> {
            try {
                run();
            } catch (Exception e) {
                log.error("Nixasoft beneficiaries: the round failed: {}", e.getMessage(), e);
            } finally {
                running.set(false);
            }
        });
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    /** One round: put new banks in line, then work on the ones that are due. */
    void run() {
        if (vendorId <= 0) {
            return;
        }
        addNewBanks();

        List<VendorBeneficiary> due =
                repository.findTop20ByVendorIdAndStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
                        vendorId, List.of(Status.NOT_SENT, Status.SENDING, Status.UNKNOWN, Status.PENDING),
                        LocalDateTime.now());
        for (VendorBeneficiary row : due) {
            PayoutBanks bank = bankRepository.findById(row.getPayoutBankId()).orElse(null);
            if (bank == null) {
                repository.delete(row);       // the merchant deleted the bank
                continue;
            }
            NixasoftReply reply = row.getStatus() == Status.NOT_SENT ? register(row, bank) : check(row);
            if (!reply.answered()) {
                break;                        // Nixasoft cannot be reached: leave the rest for later
            }
        }
    }

    private void addNewBanks() {
        for (PayoutBanks bank : repository.findBanksNotRegistered(vendorId, PageRequest.of(0, NEW_BANKS_PER_ROUND))) {
            VendorBeneficiary row = new VendorBeneficiary();
            row.setVendorId(vendorId);
            row.setPayoutBankId(bank.getId());
            row.setBeneCode("UTB" + bank.getId());
            try {
                repository.save(row);
            } catch (DataIntegrityViolationException e) {
                log.debug("Nixasoft beneficiary for bank {} is already in line", bank.getId());
            }
        }
    }

    private NixasoftReply register(VendorBeneficiary row, PayoutBanks bank) {
        row.setEmail(bank.getEmail());
        row.setMobileNumber(bank.getMobileNumber());
        row.setRequestId("REG-" + row.getBeneCode() + "-" + System.currentTimeMillis());
        row.setSends(row.getSends() + 1);
        // saved BEFORE the call: if we stop in the middle, they are asked about it instead of sent it again
        row.setStatus(Status.SENDING);
        row.setNextCheckAt(LocalDateTime.now().plusMinutes(WAIT_MINUTES[0]));
        row = save(row);

        NixasoftReply reply = client.registerBeneficiary(vendorId, new NixasoftClient.Beneficiary(
                row.getBeneCode(), PayoutService.sanitizeBeneficiaryName(bank.getHolderName()),
                bank.getAccountNumber(), bank.getIfscCode().toUpperCase(), bank.getBankName(),
                row.getMobileNumber(), row.getEmail(), row.getRequestId()));

        if (reply.kind() == NixasoftReply.Kind.NOT_SENT) {
            row.setSends(row.getSends() - 1);
            later(row, Status.NOT_SENT, reply.message());
        } else if (reply.kind() == NixasoftReply.Kind.NO_ANSWER || reply.httpStatus() >= 500) {
            later(row, Status.UNKNOWN, reply.message());
        } else if (accepted(reply)) {
            vendorSays(row, reply);
        } else if (aboutOurAccount(reply)) {
            // token, service or payload refused: nothing wrong with this beneficiary
            row.setSends(row.getSends() - 1);
            later(row, Status.NOT_SENT, reply.message());
        } else {
            // refused. It may be because they already have it, so ask before calling it failed
            NixasoftReply enquiry = client.enquireBeneficiary(vendorId, row.getBeneCode(), row.getEmail());
            if (accepted(enquiry) && enquiry.dataField("status") != null) {
                vendorSays(row, enquiry);
            } else if (enquiry.answered() && enquiry.httpStatus() < 500 && !aboutOurAccount(enquiry)) {
                row.setStatus(Status.FAILED);
                row.setMessage(reply.message());
                save(row);
                log.warn("Nixasoft refused beneficiary {} | {}", row.getBeneCode(), reply.message());
            } else {
                later(row, Status.UNKNOWN, reply.message());
            }
        }
        return reply;
    }

    private NixasoftReply check(VendorBeneficiary row) {
        NixasoftReply reply = client.enquireBeneficiary(vendorId, row.getBeneCode(), row.getEmail());
        // a row left in SENDING (we stopped during the call) is just as unknown
        Status current = row.getStatus() == Status.SENDING ? Status.UNKNOWN : row.getStatus();

        if (accepted(reply) && reply.dataField("status") != null) {
            vendorSays(row, reply);
        } else if (current == Status.UNKNOWN && reply.answered() && reply.httpStatus() < 500
                && !accepted(reply) && !aboutOurAccount(reply)) {
            // they do not have it
            if (row.getSends() >= MAX_SENDS) {
                row.setStatus(Status.FAILED);
                row.setMessage(reply.message());
                save(row);
                log.warn("Nixasoft beneficiary {} given up after {} tries", row.getBeneCode(), row.getSends());
            } else {
                later(row, Status.NOT_SENT, reply.message());
            }
        } else {
            later(row, current, reply.message());
        }
        return reply;
    }

    private static boolean accepted(NixasoftReply reply) {
        return reply.answered() && reply.httpStatus() < 300 && "TXN".equalsIgnoreCase(reply.statusCode());
    }

    /** 400, 401 and 403 are about our token, our service or the payload, not about the beneficiary. */
    private static boolean aboutOurAccount(NixasoftReply reply) {
        return reply.httpStatus() == 400 || reply.httpStatus() == 401 || reply.httpStatus() == 403;
    }

    /**
     * Only ACTIVE counts as active. Their document does not say what a rejected beneficiary looks like, so any
     * other word is kept as they sent it and asked about again, less and less often.
     */
    private void vendorSays(VendorBeneficiary row, NixasoftReply reply) {
        String status = reply.dataField("status");
        row.setVendorStatus(status);
        if (status != null && "ACTIVE".equalsIgnoreCase(status.trim())) {
            row.setStatus(Status.ACTIVE);
            row.setActivatedAt(LocalDateTime.now());
            row.setMessage(reply.message());
            save(row);
            log.info("Nixasoft beneficiary {} is active", row.getBeneCode());
        } else {
            later(row, Status.PENDING, reply.message());
        }
    }

    private void later(VendorBeneficiary row, Status status, String message) {
        Status before = row.getStatus() == Status.SENDING ? Status.NOT_SENT : row.getStatus();
        int step = before == status ? row.getChecks() : 0;
        int longest = status == Status.NOT_SENT ? NOT_SENT_LONGEST_STEP : WAIT_MINUTES.length - 1;

        row.setStatus(status);
        row.setMessage(message);
        row.setChecks(step + 1);
        row.setNextCheckAt(LocalDateTime.now().plusMinutes(WAIT_MINUTES[Math.min(step, longest)]));
        save(row);
    }

    private VendorBeneficiary save(VendorBeneficiary row) {
        row.setUpdatedAt(LocalDateTime.now());
        VendorBeneficiary saved = repository.save(row);
        return saved != null ? saved : row;
    }
}
