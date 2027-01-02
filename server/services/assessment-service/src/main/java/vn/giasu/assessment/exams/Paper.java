package vn.giasu.assessment.exams;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.common.web.ApiException;

/**
 * The pages of an exam that is taken on pictures of them, each drawn by the tutor's browser without what the learner must not see. checkedAt: when the
 * tutor last looked at exactly these pages; empty after any change.
 */
public record Paper(List<Page> pages, OffsetDateTime checkedAt) {
    public record Page(UUID fileId) {}

    /** The highest number a question may have on a page. */
    public static final int MAX_NO = 200;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Null for an exam made of typed questions. */
    public static Paper of(String json) { return json == null ? null : JSON.readValue(json, Paper.class); }

    public String json() { return JSON.writeValueAsString(this); }

    public List<UUID> files() { return pages.stream().map(Page::fileId).toList(); }

    /** The page, counted from 1; 0 when the file is none. */
    public int page(UUID file) { return files().indexOf(file) + 1; }

    /** The place as it is stored: the file follows from the number of the page. */
    public QuestionBody.Paper place(QuestionBody.Paper wanted) {
        if (wanted.page() < 1 || wanted.page() > pages.size()) throw invalid("Trang " + wanted.page() + " không có trong đề");
        if (wanted.no() < 1 || wanted.no() > MAX_NO) throw invalid("Số câu từ 1 đến " + MAX_NO);
        List<Double> box = wanted.box();
        if (box != null && (box.size() != 4 || box.contains(null) || box.stream().anyMatch(n -> !(n >= 0 && n <= 1)) || IntStream.of(0, 1).anyMatch(i -> box.get(i) + box.get(i + 2) > 1.001))) throw invalid("Vùng của câu không hợp lệ");
        return new QuestionBody.Paper(files().get(wanted.page() - 1), wanted.page(), wanted.no(), box);
    }

    private static ApiException invalid(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLACE", message); }

    /** What a typed exam can do and this one cannot, because its questions are printed on the pages. */
    public static ApiException fixed(String message) { return new ApiException(HttpStatus.BAD_REQUEST, "PAPER_FIXED", message); }
}
