package com.project2.ism.Service;

import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Password SMS to merchants and franchises:
 *  - "password changed": sent after any password change or reset has been saved;
 *  - "password expiry": one SMS a day for the last 5 days, counting the expiry date itself
 *    (password expires on the 10th: SMS on the 6th, 7th, 8th, 9th and 10th).
 *
 * The mobile number is the contact person's phone on the merchant or franchise profile, found through the
 * login email. Admin users have no mobile number, so they get no SMS.
 * Everything goes through Surepass and only when an admin has the SMS switched on and its template id is set.
 * Nothing here can fail a password change: errors are logged and swallowed.
 */
@Service
public class PasswordSmsService {

    private static final Logger log = LoggerFactory.getLogger(PasswordSmsService.class);

    /** The reminder starts this many days before the expiry date: 4, 3, 2, 1 and 0 days left = 5 SMS. */
    static final int REMINDER_DAYS_BEFORE = 4;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final UserRepository users;
    private final MerchantRepository merchants;
    private final FranchiseRepository franchises;
    private final SurepassSmsService surepass;

    public PasswordSmsService(UserRepository users, MerchantRepository merchants,
                              FranchiseRepository franchises, SurepassSmsService surepass) {
        this.users = users;
        this.merchants = merchants;
        this.franchises = franchises;
        this.surepass = surepass;
    }

    // ---------------------------------------------------------------- password changed

    /**
     * Call right after a password was saved. The SMS is sent in the background, and only after the
     * surrounding transaction has committed, so a rolled-back change never sends one.
     */
    public void notifyPasswordChanged(String email) {
        try {
            if (email == null || email.isBlank()) {
                return;
            }
            LocalDateTime when = LocalDateTime.now(IST);
            Runnable start = () -> CompletableFuture.runAsync(() -> sendPasswordChanged(email, when));
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        start.run();
                    }
                });
            } else {
                start.run();
            }
        } catch (Exception ex) {
            log.warn("Password changed SMS could not be scheduled: {}", ex.getMessage());
        }
    }

    void sendPasswordChanged(String email, LocalDateTime when) {
        try {
            if (!surepass.isActive(SurepassSmsService.PASSWORD_CHANGED)) {
                return;
            }
            User user = users.findByEmail(email).orElse(null);
            String mobile = mobileFor(email);
            if (user == null || mobile == null) {
                log.info("Password changed SMS NOT sent: no mobile number on a merchant/franchise profile for user {}",
                        user == null ? "(unknown)" : user.getId());
                return;
            }
            surepass.sendPasswordChanged(mobile, when, "PWD-CHANGE:" + user.getId() + ":" + when);
        } catch (Exception ex) {
            log.warn("Password changed SMS failed: {}", ex.getMessage());
        }
    }

    // ---------------------------------------------------------------- password expiry

    /** Runs every day (default 10:00 India time). Change it with sms.password-expiry.cron. */
    @Scheduled(cron = "${sms.password-expiry.cron:0 0 10 * * *}", zone = "Asia/Kolkata")
    public void dailyExpiryReminders() {
        try {
            sendExpiryReminders(LocalDate.now(IST));
        } catch (Exception ex) {
            log.error("Password expiry SMS run failed: {}", ex.getMessage(), ex);
        }
    }

    /**
     * Sends today's reminder to everyone whose password expires today or in the next 4 days.
     * Safe to run twice on the same day: a person gets at most one reminder a day.
     * @return how many SMS were accepted by Surepass
     */
    int sendExpiryReminders(LocalDate today) {
        if (!surepass.isActive(SurepassSmsService.PASSWORD_EXPIRY)) {
            return 0;
        }
        List<User> due = users.findByPasswordExpiryDateBetween(
                today.atStartOfDay(), today.plusDays(REMINDER_DAYS_BEFORE).atTime(LocalTime.MAX));

        int sent = 0;
        int noMobile = 0;
        for (User user : due) {
            try {
                // System / integration logins never expire and are not people.
                if ("RAZORPAY".equalsIgnoreCase(user.getRole()) || user.getPasswordExpiryDate() == null) {
                    continue;
                }
                String mobile = mobileFor(user.getEmail());
                if (mobile == null) {
                    noMobile++;
                    continue;
                }
                LocalDate expiryDay = user.getPasswordExpiryDate().toLocalDate();
                long daysLeft = ChronoUnit.DAYS.between(today, expiryDay);
                if (surepass.sendPasswordExpiry(mobile, daysLeft, expiryDay, "PWD-EXPIRY:" + user.getId() + ":" + today)) {
                    sent++;
                }
            } catch (Exception ex) {
                log.warn("Password expiry SMS failed for user {}: {}", user.getId(), ex.getMessage());
            }
        }
        log.info("Password expiry SMS run for {}: {} due, {} sent, {} without a mobile number",
                today, due.size(), sent, noMobile);
        return sent;
    }

    // ---------------------------------------------------------------- mobile number

    /** The contact person's phone on the merchant or franchise profile with this login email, or null. */
    String mobileFor(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        try {
            Optional<Merchant> merchant = merchants.findByContactPerson_Email(email);
            if (merchant.isPresent() && merchant.get().getContactPerson() != null
                    && hasText(merchant.get().getContactPerson().getPhoneNumber())) {
                return merchant.get().getContactPerson().getPhoneNumber();
            }
            Optional<Franchise> franchise = franchises.findByContactPerson_Email(email);
            if (franchise.isPresent() && franchise.get().getContactPerson() != null
                    && hasText(franchise.get().getContactPerson().getPhoneNumber())) {
                return franchise.get().getContactPerson().getPhoneNumber();
            }
        } catch (Exception ex) {
            log.warn("Could not look up the mobile number for a login: {}", ex.getMessage());
        }
        return null;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
