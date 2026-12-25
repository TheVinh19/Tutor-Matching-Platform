package vn.giasu.assessment.drafts;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** What the tutor wants generated. Everything is optional; easy, medium and hard are percentages. */
public record DraftConfig(@Min(1) @Max(50) Integer questionCount, @Min(0) @Max(100) Integer easy, @Min(0) @Max(100) Integer medium,
                          @Min(0) @Max(100) Integer hard, @Size(max = 20) List<@NotNull @Valid TopicWeight> topics, @Size(max = 1000) String note) {
    public record TopicWeight(@NotNull UUID topicId, @Min(1) @Max(100) int weight) {}

    static final DraftConfig EMPTY = new DraftConfig(null, null, null, null, null, null);

    @AssertTrue(message = "tỷ lệ dễ, trung bình, khó phải cộng lại bằng 100")
    @JsonIgnore
    public boolean isMixComplete() {
        return easy == null && medium == null && hard == null || easy != null && medium != null && hard != null && easy + medium + hard == 100;
    }
}
