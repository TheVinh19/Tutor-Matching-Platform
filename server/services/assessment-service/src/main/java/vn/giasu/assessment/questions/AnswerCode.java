package vn.giasu.assessment.questions;

import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import vn.giasu.common.web.ApiException;

/**
 * An answer is one text whatever the type: "B", "AC", "A1B0D1" (a statement left out is not in it) or what was typed. Learners see letters in the
 * order the options are shown; order holds the letters of the question in that order: "CADB" shows C first.
 */
public final class AnswerCode {
    public static final int MAX = 200;
    private static final Pattern STEPS = Pattern.compile("([A-Z][01])+");

    private AnswerCode() {}

    /** The order for one learner. rnd empty: as in the question. */
    public static String order(QuestionType type, QuestionBody body, Random rnd) {
        if (!type.lettered()) return "";
        if (rnd == null || type == QuestionType.TRUE_FALSE || body.fixedOrder()) return body.ids();
        List<String> ids = body.ids().chars().mapToObj(c -> String.valueOf((char) c)).collect(Collectors.toList());
        Collections.shuffle(ids, rnd);
        return String.join("", ids);
    }

    /** The right answer a tutor chose, in the letters of the question: in order and only letters there are. Null for none. */
    static String checked(QuestionType type, String code, String ids) {
        return code == null || code.isBlank() || !type.lettered() ? null : letters(type, code.strip(), c -> {
            if (ids.indexOf(c) < 0) throw invalid();
            return c;
        });
    }

    /** Null for no answer. */
    public static String original(QuestionType type, String shown, String order) {
        if (shown == null || shown.isBlank()) return null;
        String code = shown.strip();
        if (type == QuestionType.SHORT_ANSWER) {
            if (code.length() > MAX) throw invalid();
            return code.replace("\0", "");
        }
        return letters(type, code, c -> {
            int index = c - 'A';
            if (index < 0 || index >= order.length()) throw invalid();
            return order.charAt(index);
        });
    }

    public static String shown(QuestionType type, String original, String order) {
        return original == null || !type.lettered() ? original : letters(type, original, c -> (char) ('A' + order.indexOf(c)));
    }

    private interface Letter { char of(char c); }

    private static String letters(QuestionType type, String code, Letter to) {
        boolean steps = type == QuestionType.TRUE_FALSE;
        if (!type.lettered() || steps && !STEPS.matcher(code).matches() || type == QuestionType.MULTIPLE_CHOICE && code.length() != 1) throw invalid();
        TreeMap<Character, String> found = new TreeMap<>();
        for (int i = 0; i < code.length(); i += steps ? 2 : 1) {
            char letter = to.of(code.charAt(i));
            if (found.put(letter, steps ? letter + code.substring(i + 1, i + 2) : String.valueOf(letter)) != null) throw invalid();
        }
        return String.join("", found.values());
    }

    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ANSWER", "Câu trả lời không đúng dạng của câu hỏi"); }
}
