package vn.giasu.notification.email;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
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

    private final Mail mail;

    EmailController(Mail mail) { this.mail = mail; }

    @PostMapping("/api/v1/notifications/internal/email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void send(@Valid @RequestBody EmailRequest request) {
        try {
            mail.send(request.to(), request.subject(), request.body());
        } catch (MailException ex) {
            log.warn("SMTP server did not take the email ({})", ex.getClass().getSimpleName());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EMAIL_UNAVAILABLE", "Không thể gửi email");
        }
    }
}
