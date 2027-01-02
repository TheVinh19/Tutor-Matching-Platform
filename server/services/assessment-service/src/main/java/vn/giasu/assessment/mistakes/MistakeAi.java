package vn.giasu.assessment.mistakes;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.ai.AiClient;
import vn.giasu.assessment.ai.AiClient.AnalyseRequest;
import vn.giasu.assessment.ai.AiClient.Analysis;
import vn.giasu.assessment.ai.AiClient.Asked;
import vn.giasu.assessment.ai.AiTasks;
import vn.giasu.assessment.ai.AiTasks.Earlier;
import vn.giasu.assessment.ai.AiTasks.On;
import vn.giasu.assessment.exams.ItemResult.Outcome;
import vn.giasu.assessment.mistakes.Answers.Full;
import vn.giasu.assessment.mistakes.Answers.Ref;
import vn.giasu.assessment.mistakes.Mistakes.Topic;
import vn.giasu.assessment.practice.Practice;
import vn.giasu.assessment.practice.Practice.Made;
import vn.giasu.assessment.practice.SimilarPractice;
import vn.giasu.assessment.practice.SimilarPractice.Original;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionType;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.web.ApiException;

/**
 * AI on one answer that was wrong. It gets the question, the answer and the solution the learner may see, in words: no picture, no name, no note and no
 * comment of the tutor. Whether the learner may see it is asked again before AI is, and before anything is kept.
 */
@Component
class MistakeAi {
    enum From { AI, BANK }
    record Started(UUID analysisId, UUID taskId) {}
    record AnalyseOrder(String key, Ref occurrence, String working, String message) {}
    record SimilarOrder(String key, Ref occurrence, From from) {}
    private record Told(Analysis analysis, boolean withSolution) {}

    /** What ai-service takes of each text. */
    private static final int CONTENT = 4000, PASSAGE = 8000, OPTION = 1000;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Answers answers;
    private final Mistakes mistakes;
    private final Practice practice;
    private final SimilarPractice similar;
    private final AiTasks tasks;
    private final AiClient ai;

    MistakeAi(JdbcClient jdbc, JsonMapper json, Answers answers, Mistakes mistakes, Practice practice, SimilarPractice similar, AiTasks tasks, AiClient ai) {
        this.jdbc = jdbc;
        this.json = json;
        this.answers = answers;
        this.mistakes = mistakes;
        this.practice = practice;
        this.similar = similar;
        this.tasks = tasks;
        this.ai = ai;
    }

    @Transactional
    Started analyse(UUID learner, AnalyseOrder o, UUID clientRequestId) {
        practice.requireNoExam(learner);
        requireWords(occurrence(learner, o.key(), o.occurrence()));
        var before = tasks.earlier(learner, clientRequestId, On.MISTAKE, o);
        if (before.isPresent()) return started(before.get());
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO mistake_analyses (id, learner_id, source, source_ref, source_item) VALUES (?, ?, ?, ?, ?)")
                .params(id, learner, o.occurrence().source().name(), o.occurrence().ref(), o.occurrence().item()).update();
        tasks.startAs(learner, clientRequestId, On.MISTAKE, id, "MISTAKE", o, 1, task -> {
            Full a = still(learner, o.key(), o.occurrence());
            Asked asked = asked(a);
            return new Told(ai.analyse(new AnalyseRequest(task, learner, "LEARNER", a.subjectCode(), a.levelCode(), a.grade(), asked, answer(a), o.working(), o.message())), !asked.explanation().isEmpty());
        }, (task, told) -> {
            if (!still(learner, o.key(), o.occurrence()).explanationOpen() && told.withSolution()) throw closed();
            Analysis x = told.analysis();
            jdbc.sql("UPDATE mistake_analyses SET content = ?::jsonb, with_solution = ?, simulated = ? WHERE id = ?")
                    .params(json.writeValueAsString(new Mistakes.Findings(x.observed(), x.possible(), x.ask(), x.steps(), x.review())), told.withSolution(), "MOCK".equals(x.provider()), id).update();
            return new AiTasks.Outcome(1, Map.of(), x.provider(), x.model());
        });
        Earlier kept = tasks.earlier(learner, clientRequestId, On.MISTAKE, o).orElseThrow();
        if (!kept.target().equals(id)) jdbc.sql("DELETE FROM mistake_analyses WHERE id = ?").param(id).update(); // the same request came twice at once, and the other was first
        return started(kept);
    }

    private static Started started(Earlier e) { return new Started(e.target(), e.task()); }

    @Transactional
    Mistakes.Started similar(UUID learner, SimilarOrder o, UUID clientRequestId) {
        practice.requireNoExam(learner);
        Full a = occurrence(learner, o.key(), o.occurrence());
        if (a.type().essay()) throw new ApiException(HttpStatus.CONFLICT, "NOT_FOR_ESSAY", "Câu tự luận chưa có câu tương tự. Bạn viết lại bài rồi tự đánh giá nhé");
        Topic topic = mistakes.group(learner, o.key()).topic();
        Original original = new Original(o.key(), a.source().name(), a.ref(), a.item(), a.subjectCode(), a.levelCode(), a.grade(), topic.id(), topic.name(), a.difficulty(), a.content());
        Made made;
        if (o.from() == From.BANK) {
            made = similar.fromBank(learner, original);
        } else {
            requireWords(a);
            made = similar.byAi(learner, original, clientRequestId, o, () -> asked(still(learner, o.key(), o.occurrence())));
        }
        return new Mistakes.Started(made.sessionId(), made.created(), List.of());
    }

    /** An answer that was wrong, by what the learner may see now. */
    private Full occurrence(UUID learner, String key, Ref ref) {
        return answers.full(learner, List.of(key)).stream().filter(a -> ref.of(a) && Mistakes.mistake(a.outcome())).findFirst().orElseThrow(Mistakes::notFound);
    }

    private Full still(UUID learner, String key, Ref ref) {
        try {
            return occurrence(learner, key, ref);
        } catch (ApiException gone) {
            throw closed();
        }
    }

    private static ApiException closed() { return new ApiException(HttpStatus.CONFLICT, "SOURCE_CLOSED", "Bài nguồn vừa đóng đáp án nên AI dừng lại"); }

    private static void requireWords(Full a) {
        if (RichText.onlyPictures(a.content())) throw new ApiException(HttpStatus.CONFLICT, "PICTURE_ONLY", "Câu này là ảnh, AI chưa đọc được. Bạn luyện lại câu này hoặc lấy câu cùng chủ đề trong ngân hàng nhé");
    }

    private static Asked asked(Full a) {
        return new Asked(a.type().name(), cut(a.content(), CONTENT), cut(a.passage(), PASSAGE), a.body().texts().stream().map(t -> cut(t, OPTION)).toList(), cut(right(a), CONTENT),
                a.explanationOpen() ? cut(a.explanation(), CONTENT) : "");
    }

    private static String right(Full a) {
        return a.type() == QuestionType.SHORT_ANSWER ? a.body().accepted().stream().map(Accepted::value).collect(Collectors.joining(" hoặc ")) : words(a.type(), a.body(), a.body().correct());
    }

    /** Never letters: the learner saw them in another order. */
    private static String answer(Full a) {
        if (!a.type().essay()) return cut(words(a.type(), a.body(), a.answer()), CONTENT);
        return a.answerText() == null && a.outcome() != Outcome.BLANK ? "(Học sinh nộp ảnh bài làm, không có chữ để đọc.)" : cut(a.answerText(), CONTENT);
    }

    private static String words(QuestionType type, QuestionBody body, String code) {
        if (code == null || !type.lettered()) return code;
        int step = type == QuestionType.TRUE_FALSE ? 2 : 1;
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < code.length(); i += step) {
            all.append(all.isEmpty() ? "" : "\n").append(body.text(code.charAt(i)));
            if (step == 2) all.append(code.charAt(i + 1) == '1' ? ": đúng" : ": sai");
        }
        return all.toString();
    }

    private static String cut(String text, int most) {
        String said = text == null ? "" : RichText.spoken(text);
        return said.length() > most ? said.substring(0, most) : said;
    }
}
