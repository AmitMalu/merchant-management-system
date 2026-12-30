package com.project2.ism.Service.Nixasoft;

import com.project2.ism.DTO.PayoutDTO.PayoutCallback;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Repository.PayoutTransactionRepository;
import com.project2.ism.Service.PayoutService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Settles pending Nixasoft payouts. Their callback is not signed, so it is never believed: it only tells us which
 * payout to ask about. Money moves on the answer of the status check alone, and only when that answer names the
 * same payout and the same amount. Everything else leaves the payout pending.
 */
@Service
public class NixasoftPayoutStatusService {

    private static final Logger log = LoggerFactory.getLogger(NixasoftPayoutStatusService.class);

    /** A payout this young may still be on its way to them. */
    private static final int LEAVE_NEW_ONES_SECONDS = 90;
    private static final int CHECKS_PER_ROUND = 20;
    private static final int ADMIN_WAIT_SECONDS = 60;

    private final NixasoftClient client;
    private final PayoutTransactionRepository payouts;
    private final PayoutService payoutService;

    private final AtomicBoolean running = new AtomicBoolean();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    private final Map<Long, LocalDateTime> lastChecked = new ConcurrentHashMap<>();
    private final ExecutorService worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(200), runnable -> {
        Thread thread = new Thread(runnable, "nixasoft-status");
        thread.setDaemon(true);
        return thread;
    });

    /** 0 = Nixasoft is not set up: do nothing. */
    @Value("${nixasoft.vendor.id:0}")
    private long vendorId;

    public NixasoftPayoutStatusService(NixasoftClient client, PayoutTransactionRepository payouts,
                                       PayoutService payoutService) {
        this.client = client;
        this.payouts = payouts;
        this.payoutService = payoutService;
    }

    void setVendorId(long vendorId) {
        this.vendorId = vendorId;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    void tick() {
        if (vendorId <= 0 || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            worker.execute(() -> {
                try {
                    run();
                } catch (Exception e) {
                    log.error("Nixasoft status check round failed: {}", e.getMessage(), e);
                } finally {
                    running.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            running.set(false);
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    /** One round over the pending payouts, newest first. Older ones are asked about less often. */
    void run() {
        if (vendorId <= 0) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<PayoutTransaction> pending = payouts.findByVendorIdAndStatusAndCreatedAtBeforeOrderByCreatedAtDesc(
                vendorId, PayoutTransaction.PayoutStatus.PENDING, now.minusSeconds(LEAVE_NEW_ONES_SECONDS));
        lastChecked.keySet().retainAll(pending.stream().map(PayoutTransaction::getId).collect(Collectors.toSet()));

        int done = 0;
        for (PayoutTransaction txn : pending) {
            LocalDateTime last = lastChecked.get(txn.getId());
            if (last != null && Duration.between(last, now).compareTo(wait(txn, now)) < 0) {
                continue;
            }
            lastChecked.put(txn.getId(), now);
            if (!check(txn).answered() || ++done >= CHECKS_PER_ROUND) {
                break;                  // they cannot be reached, or enough for one round
            }
        }
    }

    private static Duration wait(PayoutTransaction txn, LocalDateTime now) {
        Duration age = txn.getCreatedAt() == null ? Duration.ZERO : Duration.between(txn.getCreatedAt(), now);
        if (age.toMinutes() < 10) {
            return Duration.ofSeconds(55);
        }
        if (age.toHours() < 1) {
            return Duration.ofMinutes(5);
        }
        return age.toHours() < 24 ? Duration.ofMinutes(30) : Duration.ofHours(6);
    }

    /** A callback arrived for this reference: ask about it soon. Returns at once. */
    public void checkSoon(String merchantRefId) {
        if (vendorId <= 0 || !asked.add(merchantRefId)) {
            return;
        }
        try {
            worker.execute(() -> {
                try {
                    checkByReference(merchantRefId);
                } catch (Exception e) {
                    log.error("Nixasoft status check failed | ref={} | {}", merchantRefId, e.getMessage(), e);
                } finally {
                    asked.remove(merchantRefId);
                }
            });
        } catch (RejectedExecutionException e) {
            asked.remove(merchantRefId);        // the scheduled round will pick it up
        }
    }

    void checkByReference(String merchantRefId) {
        PayoutTransaction txn = payouts.findByMerchantRefId(merchantRefId).orElse(null);
        if (txn == null || txn.getVendorId() == null || txn.getVendorId() != vendorId) {
            return;
        }
        client.recordCallback(vendorId, merchantRefId);
        if (txn.getStatus() != PayoutTransaction.PayoutStatus.PENDING) {
            return;
        }
        check(txn);
    }

    /**
     * The admin's "Check status" button: asks now and says what happened. The check runs on this service's own
     * thread, because a web request keeps the rows it has loaded, and a payout must be read fresh under its lock
     * before any money moves.
     */
    public String checkNow(Long payoutId) {
        if (vendorId <= 0) {
            throw new IllegalArgumentException("Nixasoft is not set up yet.");
        }
        Future<String> answer;
        try {
            answer = worker.submit(() -> checkById(payoutId));
        } catch (RejectedExecutionException e) {
            throw new IllegalArgumentException("Nixasoft checks are busy. Try again in a minute.");
        }
        try {
            return answer.get(ADMIN_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            return "Nixasoft is taking long. Refresh in a minute to see the result.";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The check was interrupted.", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalArgumentException refused) {
                throw refused;
            }
            log.error("Nixasoft status check asked by admin failed | payoutId={}", payoutId, e.getCause());
            throw new IllegalStateException("The check failed. See the server log.", e);
        }
    }

    String checkById(Long payoutId) {
        PayoutTransaction txn = payouts.findById(payoutId).orElse(null);
        if (txn == null || txn.getVendorId() == null || txn.getVendorId() != vendorId
                || txn.getStatus() != PayoutTransaction.PayoutStatus.PENDING) {
            throw new IllegalArgumentException("This payout is not waiting for Nixasoft.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (txn.getCreatedAt() != null && txn.getCreatedAt().isAfter(now.minusSeconds(LEAVE_NEW_ONES_SECONDS))) {
            throw new IllegalArgumentException("This payout was only just sent. Try again in two minutes.");
        }
        lastChecked.put(payoutId, now);
        NixasoftReply reply = client.checkStatus(vendorId, txn.getMerchantRefId());
        log.info("Nixasoft status asked by admin | ref={}", txn.getMerchantRefId());

        PayoutCallback settled = settled(txn, reply);
        if (settled == null) {
            return whyNothingChanged(reply);
        }
        apply(settled);
        // read again: what was saved is what counts, not what they said
        PayoutTransaction.PayoutStatus saved = payouts.findById(payoutId)
                .map(PayoutTransaction::getStatus).orElse(null);
        if (saved == PayoutTransaction.PayoutStatus.SUCCESS) {
            return "Nixasoft has paid it. The payout is now marked successful.";
        }
        if (saved == PayoutTransaction.PayoutStatus.FAILED) {
            return "The payout failed. The money is back in the wallet.";
        }
        return "Nixasoft gave a final result but it could not be saved. Check the server log.";
    }

    private static String whyNothingChanged(NixasoftReply reply) {
        if (!reply.answered()) {
            return "Nixasoft did not answer. The payout stays pending.";
        }
        if (reply.httpStatus() >= 300 || "ERR".equalsIgnoreCase(reply.statusCode())) {
            return "Nixasoft answered: " + (reply.message() != null ? reply.message() : "an error")
                    + ". The payout stays pending.";
        }
        String status = reply.field("status");
        if ("PENDING".equalsIgnoreCase(status)) {
            return "Nixasoft says it is still pending.";
        }
        if ("SUCCESS".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status)) {
            return "Nixasoft's answer does not match this payout, so nothing was changed. Check the server log.";
        }
        return "Nixasoft gave no final result. The payout stays pending.";
    }

    private NixasoftReply check(PayoutTransaction txn) {
        NixasoftReply reply = client.checkStatus(vendorId, txn.getMerchantRefId());
        PayoutCallback settled = settled(txn, reply);
        if (settled != null) {
            apply(settled);
        }
        return reply;
    }

    /** Locks the payout, refunds a failure once and updates the ledger: the same as a ViMoPay callback. */
    private void apply(PayoutCallback settled) {
        try {
            payoutService.handleCallback(settled);
        } catch (Exception e) {
            log.error("Nixasoft status could not be applied | ref={} | {}", settled.getMerchantRefId(),
                    e.getMessage(), e);
        }
    }

    /** The final result in the answer, or null when it must not move anything. */
    static PayoutCallback settled(PayoutTransaction txn, NixasoftReply reply) {
        if (!reply.answered() || reply.httpStatus() >= 300 || "ERR".equalsIgnoreCase(reply.statusCode())) {
            return null;
        }
        String status = reply.field("status");
        boolean success = "SUCCESS".equalsIgnoreCase(status);
        if (!success && !"FAILED".equalsIgnoreCase(status)) {
            return null;
        }
        BigDecimal amount = reply.amount("amount");
        if (!txn.getMerchantRefId().equals(reply.field("requestId"))
                || amount == null || txn.getAmount() == null || amount.compareTo(txn.getAmount()) != 0) {
            log.error("RECONCILE: Nixasoft status does not match the payout, ignored | ref={} | theirRef={} | "
                    + "ourAmount={} | theirAmount={} | status={}", txn.getMerchantRefId(),
                    reply.field("requestId"), txn.getAmount(), amount, status);
            return null;
        }

        String description = reply.field("description");
        if (description != null && description.length() > 150) {
            description = description.substring(0, 150);
        }
        PayoutCallback callback = new PayoutCallback();
        callback.setMerchantRefId(txn.getMerchantRefId());
        callback.setTxnStatus(success ? "Success" : "Failed");
        callback.setTxnStatusCode(success ? "000" : "001");
        callback.setTxnId(reply.field("orderId") != null ? reply.field("orderId") : txn.getVendorTxnId());
        callback.setRrn(reply.field("utr"));
        callback.setResponseMessage(description != null ? description : success ? "Success" : "Payout failed");
        return callback;
    }
}
