package vn.partner.mock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Mock licensed escrow partner: takes the learner's payment, holds it, refunds it, and reports back by signed webhooks. */
@SpringBootApplication
public class PartnerApplication {
    public static void main(String[] args) { SpringApplication.run(PartnerApplication.class, args); }
}
