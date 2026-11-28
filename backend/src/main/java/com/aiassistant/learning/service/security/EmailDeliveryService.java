package com.aiassistant.learning.service.security;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.config.SecurityProtectionProperties;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 邮件发送服务：支持 QQ / 163 / 阿里云等 SMTPS（465 SSL）真实发信；
 * 当 {@code app.security.mail.enabled=false} 或未配置发件人时，自动走日志模拟模式，确保本地开发与 CI 无需真实邮箱凭据。
 */
@Slf4j
@Service
public class EmailDeliveryService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final SecurityProtectionProperties properties;

    public EmailDeliveryService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            SecurityProtectionProperties properties
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.properties = properties;
    }

    public boolean isRealMailEnabled() {
        SecurityProtectionProperties.Mail mail = properties.getMail();
        return mail != null
                && mail.isEnabled()
                && StringUtils.hasText(mail.getFrom())
                && mailSenderProvider.getIfAvailable() != null;
    }

    /**
     * 发送 6 位数字验证码邮件（HTML 模板）。
     *
     * @param toEmail 收件人邮箱
     * @param purposeLabel 用途名称（如“重置登录密码”“绑定联系邮箱”）
     * @param code 6 位数字验证码
     * @param expireMinutes 有效期（分钟）
     */
    public void sendVerificationCode(String toEmail, String purposeLabel, String code, int expireMinutes) {
        String subject = "【知序】" + purposeLabel + "验证码：" + code;
        if (!isRealMailEnabled()) {
            log.info(
                    "[MAIL_MOCK] to={} purpose={} code={} expireMinutes={}（未开启真实 SMTP 发信，仅记录日志）",
                    maskEmail(toEmail),
                    purposeLabel,
                    code,
                    expireMinutes
            );
            return;
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        SecurityProtectionProperties.Mail mail = properties.getMail();
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, StandardCharsets.UTF_8.name());
            String fromAddress = mail.getFrom().trim();
            String fromName = StringUtils.hasText(mail.getFromName()) ? mail.getFromName().trim() : "知序学习助手";
            helper.setFrom(new InternetAddress(fromAddress, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail.trim());
            helper.setSubject(subject);
            helper.setText(buildHtmlBody(purposeLabel, code, expireMinutes), true);
            mailSender.send(mimeMessage);
            log.info("验证码邮件发送成功 to={} purpose={}", maskEmail(toEmail), purposeLabel);
        } catch (Exception exception) {
            log.error("验证码邮件发送失败 to={} purpose={} reason={}", maskEmail(toEmail), purposeLabel, exception.getMessage(), exception);
            throw new BusinessException(500, "验证码邮件发送失败，请稍后重试或检查邮箱地址是否正确");
        }
    }

    public static String maskEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return "";
        }
        String trimmed = email.trim();
        int atIndex = trimmed.indexOf('@');
        if (atIndex <= 1) {
            return "***" + (atIndex >= 0 ? trimmed.substring(atIndex) : "");
        }
        String local = trimmed.substring(0, atIndex);
        String domain = trimmed.substring(atIndex);
        if (local.length() <= 2) {
            return local.charAt(0) + "***" + domain;
        }
        return local.substring(0, 2) + "***" + local.charAt(local.length() - 1) + domain;
    }

    private String buildHtmlBody(String purposeLabel, String code, int expireMinutes) {
        return """
                <div style="margin:0;padding:28px 16px;background:#f5f6f2;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',sans-serif;color:#1f2a24;">
                  <div style="max-width:520px;margin:0 auto;background:#ffffff;border:1px solid #e3e8e2;border-radius:16px;overflow:hidden;box-shadow:0 8px 24px rgba(31,42,36,0.06);">
                    <div style="padding:22px 28px;background:linear-gradient(135deg,#2b6150 0%%,#3d7b67 100%%);color:#ffffff;">
                      <div style="font-size:20px;font-weight:700;letter-spacing:0.04em;">知序 · AI 智能学习助手</div>
                      <div style="margin-top:4px;font-size:13px;opacity:0.9;">账号安全验证通知</div>
                    </div>
                    <div style="padding:28px;">
                      <p style="margin:0 0 14px;font-size:15px;line-height:1.7;">你好，</p>
                      <p style="margin:0 0 20px;font-size:15px;line-height:1.7;">你正在进行<strong>%s</strong>操作，本次邮箱验证码为：</p>
                      <div style="margin:0 0 22px;padding:18px;text-align:center;background:#f2f7f4;border:1px dashed #2b6150;border-radius:12px;">
                        <span style="font-size:32px;font-weight:700;letter-spacing:0.28em;color:#2b6150;">%s</span>
                      </div>
                      <p style="margin:0 0 10px;font-size:13px;line-height:1.7;color:#55635c;">
                        验证码 <strong>%d 分钟</strong>内有效，且仅可使用一次。请勿将验证码泄露给他人。
                      </p>
                      <p style="margin:0;font-size:13px;line-height:1.7;color:#7a8881;">
                        如果这不是你本人发起的操作，请忽略此邮件，你的账号不会发生任何变化。
                      </p>
                    </div>
                    <div style="padding:14px 28px;background:#fafbf9;border-top:1px solid #eef2ed;font-size:12px;color:#8b9790;">
                      本邮件由系统自动发送，请勿直接回复。
                    </div>
                  </div>
                </div>
                """.formatted(escapeHtml(purposeLabel), escapeHtml(code), expireMinutes);
    }

    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
