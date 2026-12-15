package com.project2.ism.Service.Employee;

import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Service.MailService;
import com.project2.ism.util.ShiftRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.util.List;

/**
 * Emails a new or reset employee their temporary password. A failure never stops the action: the employee already
 * exists and the admin can use "Reset password" to try again.
 */
@Service
public class EmployeeNotificationService {

    private static final Logger log = LoggerFactory.getLogger(EmployeeNotificationService.class);

    private final MailService mailService;

    @Value("${app.employee.login-url:https://portal.utsabpay.com/login}")
    private String loginUrl;

    @Value("${security.password.expiry-days:90}")
    private int passwordExpiryDays;

    @Autowired
    public EmployeeNotificationService(MailService mailService) {
        this.mailService = mailService;
    }

    /** @return true when the email was handed to the mail service. */
    public boolean sendTemporaryPassword(EmployeeProfile profile, String temporaryPassword, boolean isReset) {
        try {
            mailService.sendHtmlEmail(List.of(profile.getEmail()),
                    isReset ? "Your UtsabPay password was reset" : "Welcome to UtsabPay – Your Login Details",
                    buildBody(profile, temporaryPassword, isReset));
            return true;
        } catch (Exception e) {
            log.error("Employee {}: email could not be handed over: {}", profile.getEmployeeCode(), e.getMessage());
            return false;
        }
    }

    String buildBody(EmployeeProfile profile, String temporaryPassword, boolean isReset) {
        String intro = isReset
                ? "Your password was reset by your administrator."
                : "Your employee account has been created on the UtsabPay admin portal.";
        String shift = profile.getShift() == null ? "" : ShiftRules.label(profile.getShift().getName(),
                profile.getShift().isAlwaysOpen(), profile.getShift().getStartTime(), profile.getShift().getEndTime());
        return """
                <div style="font-family:Arial,sans-serif;max-width:600px;margin:auto;border:1px solid #e0e0e0;border-radius:8px;overflow:hidden;">
                  <div style="background:#1a237e;padding:24px;text-align:center;">
                    <h2 style="color:#ffffff;margin:0;font-size:22px;">UtsabPay</h2>
                  </div>
                  <div style="padding:28px 32px;background:#ffffff;">
                    <p style="color:#333;font-size:15px;">Dear %s,</p>
                    <p style="color:#555;font-size:14px;">%s</p>
                    <table style="width:100%%;margin:20px 0;border-collapse:collapse;">
                      <tr><td style="padding:10px;background:#f5f5f5;border:1px solid #e0e0e0;font-weight:bold;width:35%%;">Employee ID</td><td style="padding:10px;border:1px solid #e0e0e0;">%s</td></tr>
                      <tr><td style="padding:10px;background:#f5f5f5;border:1px solid #e0e0e0;font-weight:bold;">Login email</td><td style="padding:10px;border:1px solid #e0e0e0;">%s</td></tr>
                      <tr><td style="padding:10px;background:#f5f5f5;border:1px solid #e0e0e0;font-weight:bold;">Temporary password</td><td style="padding:10px;border:1px solid #e0e0e0;font-family:monospace;">%s</td></tr>
                      <tr><td style="padding:10px;background:#f5f5f5;border:1px solid #e0e0e0;font-weight:bold;">Your shift</td><td style="padding:10px;border:1px solid #e0e0e0;">%s</td></tr>
                    </table>
                    <p style="color:#e65100;font-size:13px;">You can only log in during your shift. You will be asked to choose a new password the first time you log in, and your password expires in %d days. Please do not share it with anyone.</p>
                    <div style="text-align:center;margin:24px 0;">
                      <a href="%s" style="background:#1a237e;color:#fff;padding:12px 28px;border-radius:6px;text-decoration:none;font-size:15px;display:inline-block;">Login to UtsabPay</a>
                    </div>
                  </div>
                </div>
                """.formatted(HtmlUtils.htmlEscape(profile.getFullName()), intro,
                HtmlUtils.htmlEscape(profile.getEmployeeCode()), HtmlUtils.htmlEscape(profile.getEmail()),
                HtmlUtils.htmlEscape(temporaryPassword), HtmlUtils.htmlEscape(shift), passwordExpiryDays, loginUrl);
    }
}
