package vn.giasu.booking.plans;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.giasu.common.events.ProcessedEvents;

/** payment.events. A bean of its own: called from inside PlanPayments, handle() would run without its transaction. */
@Component
class PaymentEvents {
    private final PlanPayments payments;
    private final ProcessedEvents processed;

    PaymentEvents(PlanPayments payments, ProcessedEvents processed) {
        this.payments = payments;
        this.processed = processed;
    }

    @KafkaListener(topics = "payment.events")
    void on(String body) { payments.handle(processed.parse(body)); }
}
