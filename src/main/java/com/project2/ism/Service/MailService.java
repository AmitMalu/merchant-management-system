package com.project2.ism.Service;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    @Autowired
    private JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    /**
     * Send a plain-text email.
     */
    @Async
    public void sendEmail(List<String> to, String subject, String body) {
        sendHtmlEmail(to, subject, toHtml(body));
    }

    /**
     * Send an HTML email directly.
     * This is the core method — all emails go through here.
     *
     * Returns a CompletableFuture so callers that need to know the real
     * outcome (e.g. forgot-password, where the frontend response should
     * reflect whether the email actually went out) can await it; callers
     * that want fire-and-forget behavior (e.g. onboarding credential
     * emails, where a broken mailbox shouldn't block account creation)
     * can simply ignore the returned future, same as before.
     */
    @Async
    public CompletableFuture<Void> sendHtmlEmail(List<String> to, String subject, String htmlBody) {

        log.info("Preparing email. Recipients: {}, Subject: {}", to, subject);

        try {

            MimeMessage message = mailSender.createMimeMessage();

            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            //helper.setFrom(new InternetAddress(fromEmail, "UtsabPay"));
            helper.setFrom(new InternetAddress(fromEmail));
            helper.setTo(to.toArray(new String[0]));
            helper.setSubject(subject);
            helper.setText(htmlBody, true);

            log.info("Sending email to {}", to);

            mailSender.send(message);

            log.info("Email sent successfully to {} | Subject: {}", to, subject);

            return CompletableFuture.completedFuture(null);

        } catch (Exception e) {

            log.error(
                    "Email sending failed. Recipients: {} | Subject: {} | Error: {}",
                    to,
                    subject,
                    e.getMessage(),
                    e
            );

            CompletableFuture<Void> failed = new CompletableFuture<>();
            failed.completeExceptionally(new RuntimeException("Failed to send email: " + e.getMessage(), e));
            return failed;
        }
    }

    /**
     * Sends an HTML email with files attached and WAITS for the result (not async on purpose), for the places where
     * the sender must know whether it went out: the dispute email to the bank. Throws when it did not.
     *
     * @param replyTo optional: the admin's own address, so the bank's reply reaches them
     * @param attachments file name shown in the email -> file on disk
     */
    public void sendHtmlEmailWithAttachments(List<String> to, List<String> cc, String replyTo, String subject,
                                             String htmlBody, java.util.Map<String, java.nio.file.Path> attachments) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(fromEmail));
            helper.setTo(to.toArray(new String[0]));
            if (cc != null && !cc.isEmpty()) {
                helper.setCc(cc.toArray(new String[0]));
            }
            if (replyTo != null && !replyTo.isBlank()) {
                helper.setReplyTo(replyTo);
            }
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            if (attachments != null) {
                for (java.util.Map.Entry<String, java.nio.file.Path> a : attachments.entrySet()) {
                    helper.addAttachment(a.getKey(), new org.springframework.core.io.FileSystemResource(a.getValue()));
                }
            }
            mailSender.send(message);
            log.info("Email with {} attachment(s) sent to {} | Subject: {}",
                    attachments == null ? 0 : attachments.size(), to, subject);
        } catch (Exception e) {
            log.error("Email with attachments failed. Recipients: {} | Subject: {} | Error: {}", to, subject, e.getMessage(), e);
            throw new RuntimeException("The email could not be sent: " + e.getMessage(), e);
        }
    }

    /**
     * Wraps plain text in a minimal HTML wrapper for consistent rendering.
     */
    private String toHtml(String plainText) {
        String lines = plainText
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br/>");
        return "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#333;\">" + lines + "</div>";
    }
}
