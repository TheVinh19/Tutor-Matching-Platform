package vn.giasu.notification.email;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;

@RestController
public class EmailController {
    private static final Logger log = LoggerFactory.getLogger(EmailController.class);

    record EmailRequest(
            @NotBlank @Email @Size(max = 254) String to,
            @NotBlank @Size(max = 200) @Pattern(regexp = "[^\\r\\n]+") String subject,
            @NotBlank @Size(max = 4000) String body) {}

    private final JavaMailSender mailSender;
    private final String from;

    EmailController(JavaMailSender mailSender, @Value("${MAIL_FROM:no-reply@giasu.local}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @PostMapping("/api/v1/notifications/internal/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void send(@Valid @RequestBody EmailRequest request) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(request.to());
        message.setSubject(request.subject());
        message.setText(request.body());
        try {
            mailSender.send(message);
        } catch (MailException ex) {
            log.warn("SMTP server did not take the email ({})", ex.getClass().getSimpleName());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EMAIL_UNAVAILABLE", "Không thể gửi email");
        }
    }
}
