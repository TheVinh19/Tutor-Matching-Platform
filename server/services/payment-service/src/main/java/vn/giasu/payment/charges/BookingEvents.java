package vn.giasu.payment.charges;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.giasu.common.events.ProcessedEvents;

/** booking.events: whether the paid proposal became the confirmed schedule. */
@Component
class BookingEvents {
    private final Receipts receipts;
    private final ProcessedEvents processed;

    BookingEvents(Receipts receipts, ProcessedEvents processed) {
        this.receipts = receipts;
        this.processed = processed;
    }

    @KafkaListener(topics = "booking.events")
    void on(String body) { receipts.onBookingEvent(processed.parse(body)); }
}
