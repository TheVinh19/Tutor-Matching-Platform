package vn.giasu.payment.charges;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.giasu.common.events.ProcessedEvents;

/** booking.events: whether the paid proposal became the confirmed schedule. */
@Component
class BookingEvents {
    private final Charges charges;
    private final ProcessedEvents processed;

    BookingEvents(Charges charges, ProcessedEvents processed) {
        this.charges = charges;
        this.processed = processed;
    }

    @KafkaListener(topics = "booking.events")
    void on(String body) { charges.onBookingEvent(processed.parse(body)); }
}
