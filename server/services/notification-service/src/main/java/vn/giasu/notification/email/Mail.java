package vn.giasu.notification.email;

import java.util.Properties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/**
 * Sends one plain-text email. Demo accounts have made-up addresses, so their mail always goes to the local mailbox (Mailpit) and never
 * to the real server, also when the local one is down: the caller then gets the MailException.
 */
@Component
public class Mail {
    private static final String DEMO_DOMAIN = "@demo.giasu.vn";

    private final JavaMailSender real;
    private final JavaMailSender demo;
    private final String from;

    @Autowired
    Mail(JavaMailSender real, @Value("${MAIL_FROM:no-reply@giasu.local}") String from,
         @Value("${DEMO_MAIL_HOST:localhost}") String demoHost, @Value("${DEMO_MAIL_PORT:1025}") int demoPort) {
        this(real, local(demoHost, demoPort), from);
    }

    Mail(JavaMailSender real, JavaMailSender demo, String from) {
        this.real = real;
        this.demo = demo;
        this.from = from;
    }

    public void send(String to, String subject, String body) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        (to.toLowerCase(java.util.Locale.ROOT).endsWith(DEMO_DOMAIN) ? demo : real).send(message);
    }

    private static JavaMailSender local(String host, int port) {
        var sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setDefaultEncoding("UTF-8");
        Properties p = sender.getJavaMailProperties();
        p.put("mail.smtp.connectiontimeout", "5000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
        return sender;
    }
}
