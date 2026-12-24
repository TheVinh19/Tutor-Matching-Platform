package vn.giasu.tutor.recommend;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.recommend.Recommender.Criterion;
import vn.giasu.tutor.recommend.Recommender.Match;
import vn.giasu.tutor.recommend.Recommender.Need;
import vn.giasu.tutor.recommend.Recommender.Slot;

/** Why a tutor is recommended and what does not match yet, read from the parts of the score. Shown to the learner as is. */
final class Reasons {
    private Reasons() {}

    /** Catalog names: subjects by code, and the level asked for. */
    record Names(Map<String, String> subjects, String level) {}

    private static final String[] DAYS = {"", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật"};
    private static final double GOOD_REPUTATION = 0.6;
    private static final int MIN_SESSIONS = 5;

    /** The subjects first, then the two that add most to the score. */
    static List<String> reasons(Match m, Need need, double[] weights, Names names) {
        List<String> reasons = new ArrayList<>();
        if (m.newTutorPick()) reasons.add("Gia sư mới, phù hợp nhu cầu của bạn");
        reasons.add("Dạy " + subjects(need.subjects().stream().filter(m.tutor().subjects()::contains).toList(), names));
        Stream.of(Criterion.values()).filter(c -> c != Criterion.SUBJECT && earned(c, m))
                .sorted(Comparator.comparingDouble((Criterion c) -> weights[c.ordinal()] * m.parts()[c.ordinal()]).reversed())
                .limit(2).map(c -> text(c, m, need, names)).forEach(reasons::add);
        return reasons;
    }

    static List<String> notes(Match m, Need need, Names names) {
        List<String> notes = new ArrayList<>();
        List<String> missing = need.subjects().stream().filter(s -> !m.tutor().subjects().contains(s)).toList();
        if (!missing.isEmpty()) notes.add("Chưa dạy " + subjects(missing, names));
        if (m.price() != null && m.price() > need.budget()) notes.add("Vượt ngân sách " + money(m.price() - need.budget()) + "/buổi");
        if (m.free().size() < need.slots().size()) {
            notes.add("Rảnh " + m.free().size() + "/" + need.slots().size() + " buổi, cần đổi ca " + need.slots().stream()
                    .filter(s -> !m.free().contains(s)).map(Reasons::slot).collect(Collectors.joining(", ")));
        }
        if (need.mode() != null && m.mode() != need.mode()) notes.add("Chỉ phù hợp học " + mode(m.mode()));
        return notes;
    }

    private static boolean earned(Criterion c, Match m) {
        double part = m.parts()[c.ordinal()];
        return c == Criterion.REPUTATION ? part >= GOOD_REPUTATION && m.tutor().taught() >= MIN_SESSIONS : part == 1;
    }

    private static String text(Criterion c, Match m, Need need, Names names) {
        return switch (c) {
            case LEVEL -> "Có video dạy " + subjects(need.subjects(), names);
            case FEE -> money(m.price()) + "/buổi, trong ngân sách";
            case SCHEDULE -> "Rảnh đủ " + need.slots().size() + " buổi bạn chọn";
            case MODE -> "Dạy " + mode(m.mode()) + " như bạn muốn";
            case REPUTATION -> "Hoàn thành " + m.tutor().taught() + "/" + (m.tutor().taught() + m.tutor().failed()) + " buổi";
            case SUBJECT -> throw new IllegalArgumentException("always the first reason");
        };
    }

    private static String subjects(Collection<String> codes, Names names) {
        return codes.stream().map(names.subjects()::get).collect(Collectors.joining(", ")) + " cấp " + names.level();
    }

    private static String mode(Mode mode) { return mode == Mode.ONLINE ? "online" : "trực tiếp"; }

    private static String slot(Slot s) { return DAYS[s.day()] + " " + s.from(); }

    private static String money(long amount) { return NumberFormat.getIntegerInstance(Locale.of("vi", "VN")).format(amount) + "đ"; }
}
