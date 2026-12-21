package com.project2.ism.Service.Chargeback;

import com.project2.ism.Model.Chargeback.ChargebackCase;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Service.MailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The emails of the chargeback flow: the merchant is told at each change, and the admin writes to the bank.
 *
 * Emails to the merchant go out only AFTER the database change is committed (so nobody is told about a change that was
 * rolled back) and never stop the work if they fail. The email to the bank is different: it is sent while the admin
 * waits, and a failure is shown to them and undoes the change, so "sent to the bank" is never recorded for an email
 * that did not go out.
 */
@Component
public class ChargebackNotificationService {

    private static final Logger log = LoggerFactory.getLogger(ChargebackNotificationService.class);

    private final MailService mailService;
    private final MerchantRepository merchantRepository;
    private final String portalUrl;

    public ChargebackNotificationService(MailService mailService, MerchantRepository merchantRepository,
                                         @Value("${app.chargeback.portal-url:https://portal.utsabpay.com}") String portalUrl) {
        this.mailService = mailService;
        this.merchantRepository = merchantRepository;
        this.portalUrl = portalUrl;
    }

    /** Tells the merchant about a change on a case, once the change is committed. */
    public void notifyMerchant(ChargebackCase c, String headline, String detail) {
        Long merchantId = c.getMerchantId();
        String caseNumber = c.getCaseNumber();
        String txnRef = c.getTransactionRef();
        afterCommit(() -> {
            try {
                Merchant m = merchantRepository.findById(merchantId).orElse(null);
                String to = m == null || m.getContactPerson() == null ? null : m.getContactPerson().getEmail();
                if (to == null || to.isBlank()) {
                    log.warn("Chargeback {}: the merchant {} has no email, not notified", caseNumber, merchantId);
                    return;
                }
                String name = m.getBusinessName() != null ? m.getBusinessName() : m.getLegalName();
                String html = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#333;\">"
                        + "<p>Dear " + esc(name) + ",</p>"
                        + "<p><b>" + esc(headline) + "</b></p>"
                        + "<p>Case: <b>" + esc(caseNumber) + "</b><br/>Transaction: " + esc(txnRef) + "</p>"
                        + (detail == null || detail.isBlank() ? "" : "<p>" + esc(detail).replace("\n", "<br/>") + "</p>")
                        + "<p>Please log in to the portal and open <b>Chargebacks</b> to see the case and reply: "
                        + esc(portalUrl) + "</p>"
                        + "<p>Regards,<br/>UtsabPay</p></div>";
                mailService.sendHtmlEmail(List.of(to), "Chargeback " + caseNumber + ": " + headline, html);
            } catch (Exception e) {
                log.error("Chargeback {}: the merchant email failed", caseNumber, e);
            }
        });
    }

    /** Sends the dispute email to the bank, with attachments. Throws when it could not be sent. */
    public void sendToBank(List<String> to, List<String> cc, String replyTo, String subject, String messageText,
                           ChargebackCase c, Map<String, Path> attachments) {
        String html = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#333;\">"
                + "<p>" + esc(messageText).replace("\n", "<br/>") + "</p>"
                + "<table style=\"border-collapse:collapse;font-size:13px;\">"
                + row("Our case number", c.getCaseNumber())
                + row("Bank reference", c.getBankReference())
                + row("Transaction", c.getTransactionRef())
                + row("RRN", c.getRrn())
                + row("Disputed amount", c.getDisputedAmount() == null ? null : c.getDisputedAmount().toPlainString())
                + "</table></div>";
        mailService.sendHtmlEmailWithAttachments(to, cc, replyTo, subject, html, attachments);
    }

    private static String row(String label, String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return "<tr><td style=\"padding:2px 12px 2px 0;color:#666;\">" + esc(label) + "</td><td><b>" + esc(value) + "</b></td></tr>";
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }

    private static void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
