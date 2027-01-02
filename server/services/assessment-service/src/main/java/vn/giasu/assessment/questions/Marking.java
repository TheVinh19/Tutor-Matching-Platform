package vn.giasu.assessment.questions;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import vn.giasu.assessment.questions.QuestionBody.Accepted;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionBody.Spaces;

/** How much of a question an answer is worth, from 0 to 1. The same everywhere a question is marked by itself. */
public final class Marking {
    /** For 0 to 4 right statements out of 4, as in the national exam since 2025. */
    private static final double[] STEPS = {0, .1, .25, .5, 1};
    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d{1,40}([.,]\\d{0,40})?|[.,]\\d{1,40})");

    /** A number as it was typed: 1/3 has no decimal form that is equal to it. bottom is above 0. */
    public record Ratio(BigDecimal top, BigDecimal bottom) {
        private static final Ratio ZERO = new Ratio(BigDecimal.ZERO, BigDecimal.ONE);

        public boolean negative() { return top.signum() < 0; }

        boolean near(Ratio o, Ratio tolerance) {
            BigDecimal apart = top.multiply(o.bottom).subtract(o.top.multiply(bottom)).abs();
            return apart.multiply(tolerance.bottom).compareTo(tolerance.top.multiply(bottom).multiply(o.bottom)) <= 0;
        }
    }

    private Marking() {}

    /** answer: in the letters of the question, not as shown. */
    public static double credit(QuestionType type, QuestionBody body, String answer) {
        if (answer == null) return 0;
        return switch (type) {
            case MULTIPLE_CHOICE -> answer.equals(body.correct()) ? 1 : 0;
            case MULTI_SELECT -> several(body, answer);
            case TRUE_FALSE -> statements(body, answer);
            case SHORT_ANSWER -> body.accepted().stream().anyMatch(a -> same(a, answer)) ? 1 : 0;
            case ESSAY -> 0;
        };
    }

    /** How statements and several right options are marked; empty for the other kinds. */
    public static Rule rule(QuestionType type, QuestionBody body) {
        return switch (type) {
            case MULTI_SELECT -> body.rule() == Rule.PARTIAL ? Rule.PARTIAL : Rule.ALL_OR_NOTHING;
            case TRUE_FALSE -> body.options().size() == 4 && body.rule() != Rule.EQUAL ? Rule.STEPS : Rule.EQUAL;
            default -> null;
        };
    }

    private static double several(QuestionBody body, String answer) {
        if (body.correct() == null) return 0;
        if (rule(QuestionType.MULTI_SELECT, body) != Rule.PARTIAL) return answer.equals(body.correct()) ? 1 : 0;
        double right = body.correct().length(), wrong = body.options().size() - right;
        long hits = answer.chars().filter(c -> body.correct().indexOf(c) >= 0).count();
        return Math.max(0, hits / right - (wrong == 0 ? 0 : (answer.length() - hits) / wrong));
    }

    private static double statements(QuestionBody body, String answer) {
        if (body.correct() == null) return 0;
        int right = 0, all = body.options().size();
        for (int i = 0; i + 1 < answer.length(); i += 2) if (body.correct().contains(answer.substring(i, i + 2))) right++;
        return rule(QuestionType.TRUE_FALSE, body) == Rule.STEPS ? STEPS[right] : (double) right / all;
    }

    private static boolean same(Accepted accepted, String answer) {
        if (accepted.kind() == Accepted.Kind.TEXT) return text(accepted, accepted.value()).equals(text(accepted, answer));
        Optional<Ratio> wanted = number(accepted.value()), given = number(answer);
        return wanted.isPresent() && given.isPresent()
                && wanted.get().near(given.get(), accepted.tolerance() == null ? Ratio.ZERO : number(accepted.tolerance()).orElse(Ratio.ZERO));
    }

    private static String text(Accepted how, String value) {
        String text = Normalizer.normalize(value, Normalizer.Form.NFC).strip();
        if (how.spaces() == Spaces.IGNORE) text = text.replaceAll("\\s+", "");
        else if (how.spaces() != Spaces.KEEP) text = text.replaceAll("\\s+", " ");
        return how.matchCase() ? text : text.toLowerCase(Locale.ROOT);
    }

    public static boolean sameNumber(String a, String b) { return number(a).flatMap(x -> number(b).filter(y -> x.near(y, Ratio.ZERO))).isPresent(); }

    /** "3,5", "3.5", "-2" and "1/3". One point or comma is the decimal one; with two it is not clear what is meant, so it is no number. */
    public static Optional<Ratio> number(String text) {
        String[] parts = text.replaceAll("[\\s\\u00a0]+", "").replace('−', '-').split("/", -1);
        if (parts.length > 2 || !NUMBER.matcher(parts[0]).matches()) return Optional.empty();
        BigDecimal top = new BigDecimal(parts[0].replace(',', '.'));
        if (parts.length == 1) return Optional.of(new Ratio(top, BigDecimal.ONE));
        if (!NUMBER.matcher(parts[1]).matches()) return Optional.empty();
        BigDecimal bottom = new BigDecimal(parts[1].replace(',', '.'));
        return bottom.signum() == 0 ? Optional.empty() : Optional.of(bottom.signum() < 0 ? new Ratio(top.negate(), bottom.negate()) : new Ratio(top, bottom));
    }
}
