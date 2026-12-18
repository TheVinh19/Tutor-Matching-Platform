package vn.partner.mock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Mock partner: a fallback payment page, and the one who carries out refunds from the platform's account. Reports back by signed webhooks. */
@SpringBootApplication
public class PartnerApplication {
    public static void main(String[] args) { SpringApplication.run(PartnerApplication.class, args); }
}
