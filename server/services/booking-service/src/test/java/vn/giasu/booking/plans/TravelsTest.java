package vn.giasu.booking.plans;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TravelsTest {
    @Test
    void theEstimateGrowsWithTheStraightLineAndRoundsUp() {
        assertEquals(10, Travels.minutes(0)); // still a door to get to
        assertEquals(50, Travels.minutes(10)); // 39 + 10 minutes
        assertEquals(60, Travels.minutes(12.8));
        assertEquals(65, Travels.minutes(12.9)); // the first that does not fit the 60-minute gap
        assertEquals(111.2, Travels.km(21, 105, 22, 105), 0.1);
    }
}
