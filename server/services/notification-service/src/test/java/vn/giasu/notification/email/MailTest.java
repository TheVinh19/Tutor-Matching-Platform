package vn.giasu.notification.email;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class MailTest {
    final JavaMailSender real = mock(JavaMailSender.class);
    final JavaMailSender demo = mock(JavaMailSender.class);
    final Mail mail = new Mail(real, demo, "no-reply@giasu.local");

    @Test
    void demoAccountsNeverReachTheRealServer() {
        mail.send("tutor1@demo.giasu.vn", "Tiêu đề", "Nội dung");
        doThrow(new MailSendException("down")).when(demo).send(any(SimpleMailMessage.class));
        assertThrows(MailSendException.class, () -> mail.send("Tutor1@DEMO.giasu.vn", "Tiêu đề", "Nội dung"));
        verify(real, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void everyoneElseUsesTheRealServer() {
        mail.send("someone@example.org", "Tiêu đề", "Nội dung");
        mail.send("demo.giasu.vn@example.org", "Tiêu đề", "Nội dung");
        verify(real, org.mockito.Mockito.times(2)).send(any(SimpleMailMessage.class));
        verify(demo, never()).send(any(SimpleMailMessage.class));
    }
}
