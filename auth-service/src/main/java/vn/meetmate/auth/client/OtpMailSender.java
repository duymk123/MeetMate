package vn.meetmate.auth.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.service.OtpChallenges;
import vn.meetmate.auth.service.OtpPurpose;

/**
 * Email OTP gửi thẳng qua SMTP, không qua Kafka, để báo lỗi gửi ngay cho khách (UC-AUTH-01 E8). Dev dùng Mailpit
 * (docs/local-development.md). Không log OTP, không log địa chỉ email (P13).
 */
@Component
public class OtpMailSender {
    private static final Logger log = LoggerFactory.getLogger(OtpMailSender.class);

    private final JavaMailSender mail;
    private final String from;

    public OtpMailSender(JavaMailSender mail, @Value("${meetmate.mail.from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    /** Gửi lỗi thì ném EMAIL_DELIVERY_FAILED. */
    public void send(String to, String otp, OtpPurpose purpose) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        long minutes = OtpChallenges.OTP_TTL.toMinutes();
        if (purpose == OtpPurpose.REGISTER) {
            message.setSubject("Mã xác minh đăng ký MeetMate");
            message.setText("""
                    Mã xác minh email của bạn là %s.

                    Mã có hiệu lực trong %d phút. Không chia sẻ mã này với bất kỳ ai.
                    Nếu bạn không đăng ký tài khoản MeetMate, hãy bỏ qua email này.
                    """.formatted(otp, minutes));
        } else {
            message.setSubject("Mã đặt lại mật khẩu MeetMate");
            message.setText("""
                    Mã đặt lại mật khẩu của bạn là %s.

                    Mã có hiệu lực trong %d phút. Không chia sẻ mã này với bất kỳ ai.
                    Nếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này; mật khẩu hiện tại vẫn giữ nguyên.
                    """.formatted(otp, minutes));
        }
        try {
            mail.send(message);
        } catch (MailException error) {
            log.warn("OTP email could not be sent: {}", error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.EMAIL_DELIVERY_FAILED, "Could not send the verification email");
        }
    }
}
