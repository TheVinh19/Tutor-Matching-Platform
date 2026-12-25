package vn.giasu.assessment.exams;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class OptionOrderTest {
    @Test
    void optionOrderIsAPermutation() {
        Random rnd = new Random(4);
        for (int i = 0; i < 20; i++) {
            String order = ExamController.shuffledOrder(rnd);
            assertEquals(List.of('A', 'B', 'C', 'D'), order.chars().sorted().mapToObj(c -> (char) c).toList());
        }
    }
}
