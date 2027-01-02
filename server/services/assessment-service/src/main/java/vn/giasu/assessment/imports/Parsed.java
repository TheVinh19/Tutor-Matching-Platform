package vn.giasu.assessment.imports;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import vn.giasu.assessment.questions.QuestionType;

/** An exam as it was understood. Whatever is not sure is a problem for the tutor, never a guess. */
public record Parsed(List<Section> sections, List<Stimulus> stimuli, List<Question> questions, List<Leftover> leftovers, KeyTable keyTable) {
    /** What the tutor has to look at before the question counts as read. */
    public static final String UNCERTAIN = "ANSWER_UNCERTAIN", CONFLICT = "ANSWER_CONFLICT", MISSING = "ANSWER_MISSING", INCOMPLETE = "ANSWER_INCOMPLETE", UNREADABLE = "UNREADABLE",
            HARD_TO_READ = "HARD_TO_READ";

    /** ref: the block it begins with; empty for questions before the first heading. */
    public record Section(String ref, String title, String instructions, Double points) {}
    public record Stimulus(String ref, String section, String content, List<String> blocks) {}
    /** Where an answer was written. value: in the code of AnswerCode, or the text of a short answer. */
    public record Source(Where where, String value, String block) {
        public enum Where { LINE, TABLE, EMPHASIS }
    }
    /** ref: the block it begins with. suggested: an answer only the look of the text shows, or one that lacks a statement. */
    public record Question(String ref, String section, String stimulus, int no, QuestionType type, String content, List<String> options, String correct, String suggested, String explanation,
                           Double points, List<String> blocks, List<Source> answerFrom, List<String> problems) {}
    /** Text that belongs to no question. */
    public record Leftover(String block, String text) {}
    /** One number of the table of keys. question: whose answer it is; empty when there is none. */
    public record Key(int part, int no, String value, String block, String question) {}
    /** matched: every number belongs to one question and every question has a number. If not, no answer comes from the table until the tutor says how they go together. */
    public record KeyTable(List<Key> keys, boolean matched) {}

    /** The numbers left out between two questions of one part: what the reading may have taken for a piece of the question before. */
    public List<Integer> missing() {
        List<Integer> missing = new ArrayList<>();
        for (int i = 1; i < questions.size(); i++) {
            Question before = questions.get(i - 1), next = questions.get(i);
            if (Objects.equals(before.section(), next.section())) for (int no = before.no() + 1; no < next.no() && missing.size() < 50; no++) missing.add(no);
        }
        return missing;
    }
}
