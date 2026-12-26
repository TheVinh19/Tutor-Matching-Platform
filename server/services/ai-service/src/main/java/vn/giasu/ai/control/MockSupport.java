package vn.giasu.ai.control;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The mock provider helping customer care staff. Its drafts may be sent to a real person, so unlike its other answers they are not marked in the
 * text; the page says that they are simulated.
 */
final class MockSupport {
    private static final JsonMapper JSON = JsonMapper.shared();
    /** code: of care-service; words: without diacritics; about: in a sentence. */
    private record Topic(String code, String words, String about) {}

    /** The first that fits counts. */
    private static final List<Topic> TOPICS = List.of(new Topic("REFUND", "hoan (tien|phi|hoc phi)|tra lai tien", "hoàn tiền"),
            new Topic("PAYOUT", "rut tien|chi tra|nhan tien day|tien day", "chi trả cho gia sư"), new Topic("PLATFORM_FEE", "phi (he thong|nen tang)", "phí hệ thống"),
            new Topic("PAYMENT", "thanh toan|hoa don|chuyen khoan|tru tien", "thanh toán"), new Topic("ABSENCE", "vang mat|bao vang|khong (den|day|vao lop)", "vắng mặt"),
            new Topic("CANCEL", "huy", "hủy buổi học"), new Topic("SCHEDULE", "doi (lich|gio|buoi)|hoc bu|lich (hoc|day|ranh)", "lịch học"),
            new Topic("DISPUTE", "khieu nai|tranh chap", "khiếu nại"), new Topic("VIOLATION", "vi pham|lua dao|xuc pham|quay roi", "vi phạm"),
            new Topic("RANK_EXP", "len hang|xep hang|exp", "Hạng và EXP"), new Topic("EXAM", "bai kiem tra|bang diem|de thi", "bài kiểm tra"),
            new Topic("ACCOUNT", "mat khau|dang (nhap|ky)|tai khoan", "tài khoản"), new Topic("TUTOR_BOOKING", "dat lich|(tim|chon) gia su", "chọn gia sư"),
            new Topic("PROFILE", "ho so|anh dai dien", "hồ sơ"), new Topic("TECHNICAL", "loi|treo|khong (tai|mo|bam) duoc|micro", "lỗi kỹ thuật"));
    private static final List<String> HURT = List.of("REFUND", "PAYMENT", "ABSENCE", "DISPUTE", "VIOLATION");
    private static final int SHOWN = 200;

    private MockSupport() {}

    /** Rewrites the draft, or else answers with the first source, or else asks and promises to look. */
    static String reply(JsonNode data) {
        String draft = data.path("draft").asString("").strip();
        String instruction = plain(data.path("instruction").asString(""));
        JsonNode source = data.path("sources").path(0);
        if (!draft.isEmpty()) {
            if (has(instruction, "ngan (gon|hon)|rut gon")) {
                String[] sentences = draft.split("(?<=[.!?])\\s+");
                draft = String.join(" ", List.of(sentences).subList(0, Math.ceilDiv(sentences.length, 2)));
            } else {
                if (!has(plain(draft), "^(chao|da|xin chao)")) draft = "Chào bạn, " + draft;
                if (!has(plain(draft), "cam on")) draft += (draft.matches("(?s).*[.!?]") ? "" : ".") + " Cảm ơn bạn đã thông cảm.";
            }
            return answer(Map.of("text", draft, "sources", List.of()));
        }
        if (source.isMissingNode()) {
            return answer(Map.of("text", "Chào bạn, mình đã đọc yêu cầu của bạn. Để kiểm tra chính xác, bạn cho mình biết thêm thời điểm xảy ra, buổi học hoặc giao dịch "
                    + "liên quan nhé. Mình sẽ kiểm tra rồi trả lời bạn tại đây.", "sources", List.of()));
        }
        return answer(Map.of("text", "Chào bạn, theo quy định của Lumi: " + source.path("text").asString("") + " Bạn còn vướng chỗ nào thì nhắn lại tại đây nhé.",
                "sources", List.of(source.path("ref").asString(""))));
    }

    static String summary(JsonNode data, String conversation) {
        JsonNode lines = JSON.readTree(conversation);
        List<String> asked = said(lines, "USER"), answered = said(lines, "STAFF");
        String text = asked.isEmpty() ? "Người dùng chưa viết nội dung nào." : "Người dùng nêu: " + cut(asked.getFirst());
        if (asked.size() > 1) text += "\nTin mới nhất của người dùng: " + cut(asked.getLast());
        text += answered.isEmpty() ? "\nNhân viên chưa trả lời." : "\nNhân viên trả lời gần nhất: " + cut(answered.getLast());
        text += switch (data.path("purpose").asString("")) {
            case "HANDOVER" -> "\nViệc còn lại: đọc tin mới nhất và trả lời người dùng.";
            case "ADMIN" -> "\nCần Admin quyết định: hướng xử lý cho yêu cầu này.";
            default -> "";
        };
        return answer(Map.of("text", text));
    }

    static String triage(String conversation) {
        String asked = plain(String.join(" ", said(JSON.readTree(conversation), "USER")));
        String category = TOPICS.stream().filter(t -> has(asked, t.words())).map(Topic::code).findFirst().orElse("OTHER");
        return answer(Map.of("category", category, "priority", has(asked, "gap|khan cap|ngay bay gio") ? "URGENT" : HURT.contains(category) ? "HIGH" : "NORMAL"));
    }

    /** From a rule when there is one. Never from the conversation: that is about one person. */
    static String faq(JsonNode data) {
        JsonNode source = data.path("sources").path(0);
        if (!source.isMissingNode()) return answer(Map.of("question", source.path("title").asString(""), "answer", source.path("text").asString(""), "tags", ""));
        String about = TOPICS.stream().filter(t -> t.code().equals(data.path("category").asString(""))).map(Topic::about).findFirst().orElse("");
        return answer(Map.of("question", about.isEmpty() ? "Gặp vấn đề này thì làm thế nào?" : "Gặp vấn đề về " + about + " thì làm thế nào?",
                "answer", "Viết các bước xử lý chung ở đây, không ghi tên, số tiền hay mã giao dịch của một người.", "tags", about));
    }

    private static String answer(Map<String, ?> fields) {
        var all = JSON.createObjectNode().put("refusal", "NONE");
        fields.forEach((name, value) -> all.set(name, JSON.valueToTree(value)));
        return all.toString();
    }

    private static List<String> said(JsonNode lines, String role) {
        return lines.valueStream().filter(l -> role.equals(l.path("role").asString(""))).map(l -> l.path("text").asString("")).toList();
    }

    private static String cut(String text) { return text.length() <= SHOWN ? text : text.substring(0, SHOWN) + "…"; }

    private static boolean has(String plain, String words) { return Pattern.compile("\\b(?:" + words + ")\\b").matcher(plain).find(); }

    private static String plain(String text) {
        return Normalizer.normalize(text.toLowerCase().replace('đ', 'd'), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }
}
