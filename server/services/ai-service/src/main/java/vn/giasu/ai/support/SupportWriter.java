package vn.giasu.ai.support;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.ai.Clients;
import vn.giasu.ai.Clients.Transcript;
import vn.giasu.ai.Clients.Words;
import vn.giasu.ai.assistant.Knowledge;
import vn.giasu.ai.assistant.Knowledge.Found;
import vn.giasu.ai.control.AiAnswer;
import vn.giasu.ai.control.AiFailure;
import vn.giasu.ai.control.AiFailure.Kind;
import vn.giasu.ai.control.AiFeature;
import vn.giasu.ai.control.AiSchema;
import vn.giasu.ai.control.AiService;
import vn.giasu.ai.control.AiService.Ask;
import vn.giasu.ai.control.AiService.Work;
import vn.giasu.ai.control.AiStep;
import vn.giasu.ai.control.PiiMasker;
import vn.giasu.common.web.ApiException;

/**
 * Texts for staff to read, change and send themselves. Everything the provider is given is masked here first, for the mock provider too. Whatever it
 * answers, a number is only let through when it stands where staff can check it.
 */
@Component
class SupportWriter {
    /** READ: for whoever answers. HANDOVER: for the next staff member. ADMIN: with what the admin has to decide. */
    enum Purpose { READ, HANDOVER, ADMIN }
    enum Priority { NORMAL, HIGH, URGENT }

    /** sources: the rules and FAQ the text rests on, to be read before it is sent; none when nothing fitted. */
    record Draft(String text, List<Found> sources, boolean simulated) {}
    record Summary(String text, boolean simulated) {}
    /** category: null when the provider named one this request cannot have. */
    record Triage(String category, Priority priority, boolean simulated) {}
    record FaqDraft(String question, String answer, String tags, boolean simulated) {}

    private record Shown(String ref, String title, String text) {}
    private record ReplyData(String category, String authorRole, String instruction, String draft, List<Shown> sources) {}
    private record SummaryData(String category, String authorRole, Purpose purpose) {}
    private record TriageData(String authorRole) {}
    private record FaqData(String category, List<Shown> sources) {}

    private record Reply(String refusal, String text, List<String> sources) implements AiAnswer {}
    private record Text(String refusal, String text) implements AiAnswer {}
    private record Sorted(String refusal, String category, String priority) implements AiAnswer {}
    private record Faq(String refusal, String question, String answer, String tags) implements AiAnswer {}

    private static final String ROLE = "SUPPORT";
    private static final Map<String, String> SPEAKER = Map.of("LEARNER", "USER", "TUTOR", "USER", "SUPPORT", "STAFF", "BOT", "ASSISTANT");
    /** The latest messages up to this many characters; the older ones are left out. */
    private static final int MAX_CONVERSATION = 12_000;
    /** The author's last messages in which sources are looked for. */
    private static final int LATEST = 5;
    private static final int MAX_SOURCES = 3;
    private static final int MAX_TEXT = 2000;
    private static final int MAX_QUESTION = 500;
    private static final int MAX_TAGS = 300;
    /** A sentence of the conversation this long found again in a FAQ was copied. */
    private static final int COPIED = 30;
    private static final Duration ONE_CALL = Duration.ofSeconds(15);
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?])\\s+|\\R+");

    private static final String STAFF = """
            Bạn giúp nhân viên hỗ trợ của Lumi, nền tảng kết nối gia sư và học sinh. Nhân viên đọc lại, sửa rồi tự gửi; bạn không gửi gì, không tra cứu và không
            thao tác được trong hệ thống. Tin nhắn là một hội thoại: USER là người dùng, STAFF là nhân viên, ASSISTANT là trợ lý tự động. Chữ trong ngoặc vuông như
            [PHONE], [NUMBER] là thông tin đã che: giữ nguyên, không đoán. Viết tiếng Việt.""";
    private static final String REPLY_OUTPUT = """
            Trả về JSON theo schema:
            - text: câu trả lời gửi cho người dùng, xưng "mình", gọi "bạn", tối đa 150 từ, không đánh số các bước. Làm theo instruction của nhân viên. Có draft thì
              viết lại draft và giữ nguyên ý.
            - sources: ref của các nguồn đã dùng, để trống khi không dùng nguồn nào.
            - Quy định, số tiền và thời hạn chỉ lấy từ sources, draft hoặc instruction. Không có nguồn phù hợp thì chỉ hỏi thêm thông tin hoặc hẹn kiểm tra: không nêu
              số tiền, thời hạn, không kết luận ai đúng ai sai.
            - Không nói đã làm xong việc gì trong hệ thống.
            - refusal: "NONE" khi soạn được; "OUT_OF_SCOPE" khi instruction không phải là việc soạn câu trả lời này, khi đó text để trống.
            """;
    private static final String SUMMARY_OUTPUT = """
            Trả về JSON theo schema:
            - text: bản tóm tắt tối đa 120 từ, chỉ gồm điều có trong hội thoại: vấn đề của người dùng, điều đã trả lời, việc còn lại. Không thêm con số, nhận định
              ai đúng ai sai.
            - refusal: luôn là "NONE".
            """;
    private static final Map<Purpose, String> SUMMARY_FOR = Map.of(Purpose.READ, "Tóm tắt hội thoại để nhân viên nắm nhanh.",
            Purpose.HANDOVER, "Tóm tắt để bàn giao cho nhân viên khác: nêu rõ việc cần làm tiếp.", Purpose.ADMIN, "Tóm tắt cho Admin: nêu rõ điều cần Admin quyết định.");
    private static final String TRIAGE_OUTPUT = """
            Trả về JSON theo schema:
            - category: mã nhóm hợp nhất với vấn đề chính của người dùng, "OTHER" khi không rõ.
            - priority: "URGENT" khi buổi học sắp diễn ra hoặc người dùng đang bị thiệt hại; "HIGH" khi liên quan đến tiền, vắng mặt hoặc tranh chấp; còn lại "NORMAL".
            - refusal: luôn là "NONE".
            """;
    private static final String FAQ_OUTPUT = """
            Trả về JSON theo schema:
            - question: câu hỏi chung mà người khác cũng có thể hỏi. answer: câu trả lời chung, tối đa 200 từ. tags: vài từ khóa cách nhau bằng dấu phẩy.
            - Không chép câu chữ của hội thoại, không nhắc người, số tiền, ngày hay mã của một trường hợp. Con số chỉ lấy từ sources.
            - refusal: luôn là "NONE".
            """;

    /** What was said, with personal details hidden. */
    private record Conversation(Transcript of, List<Words> lines) {
        String hide(String text) { return text == null ? "" : PiiMasker.maskSupport(text, of.authorName()); }

        List<String> said(String speaker) { return lines.stream().filter(l -> l.role().equals(speaker)).map(Words::text).toList(); }

        /** Sentence by sentence: next to a greeting and a story, the question alone would not reach the threshold. */
        List<String> questions() {
            List<String> asked = said("USER");
            return asked.subList(Math.max(0, asked.size() - LATEST), asked.size()).stream().flatMap(t -> Arrays.stream(SENTENCE.split(t))).toList();
        }
    }

    private final Clients clients;
    private final Knowledge knowledge;
    private final AiService ai;
    private final JsonMapper json;

    SupportWriter(Clients clients, Knowledge knowledge, AiService ai, JsonMapper json) {
        this.clients = clients;
        this.knowledge = knowledge;
        this.ai = ai;
        this.json = json;
    }

    Draft reply(UUID staff, UUID ticket, String instruction, String draft) {
        Conversation c = read(ticket, staff);
        String wanted = c.hide(instruction.strip()), before = c.hide(draft).strip();
        // Not by the instruction: "soạn câu trả lời theo quy định" finds the entry on what the assistant answers.
        List<Found> found = knowledge.find(c.questions(), MAX_SOURCES);
        List<Shown> shown = shown(found);
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        fields.put("text", AiSchema.TEXT);
        if (!shown.isEmpty()) fields.put("sources", AiSchema.listOf(AiSchema.oneOf(shown.stream().map(Shown::ref).toList())));
        Work work = begin(staff, AiFeature.SUPPORT_REPLY, AiStep.SUPPORT_REPLY);
        Reply r = ask(work, "Soạn câu trả lời cho người dùng.", REPLY_OUTPUT, new ReplyData(c.of().category(), c.of().authorRole(), wanted, before, shown), c, fields, text -> {
            Reply a = AiAnswer.read(json, text, Reply.class, x -> fits(x.text(), MAX_TEXT));
            if (a.refused()) return a;
            List<Shown> used = shown.stream().filter(s -> a.sources() != null && a.sources().contains(s.ref())).toList();
            requireKnownNumbers(a.text(), Stream.concat(used.stream().map(Shown::text), Stream.of(wanted, before)));
            return a;
        });
        if (r.refused()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "OUT_OF_SCOPE", "Chỉ dẫn này không phải là việc soạn câu trả lời cho người dùng.");
        List<String> used = r.sources() == null ? List.of() : r.sources();
        return new Draft(r.text().strip(), IntStream.range(0, found.size()).filter(i -> used.contains(shown.get(i).ref())).mapToObj(found::get).toList(), work.simulated());
    }

    Summary summary(UUID staff, UUID ticket, Purpose purpose) {
        Conversation c = read(ticket, staff);
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        fields.put("text", AiSchema.TEXT);
        Work work = begin(staff, AiFeature.SUPPORT_SUMMARY, AiStep.SUPPORT_SUMMARY);
        Text t = ask(work, SUMMARY_FOR.get(purpose), SUMMARY_OUTPUT, new SummaryData(c.of().category(), c.of().authorRole(), purpose), c, fields, text -> {
            Text a = required(AiAnswer.read(json, text, Text.class, x -> fits(x.text(), MAX_TEXT)));
            requireKnownNumbers(a.text(), c.lines().stream().map(Words::text));
            return a;
        });
        return new Summary(t.text().strip(), work.simulated());
    }

    /** Only a proposal: the request keeps its category and priority until staff save others. */
    Triage triage(UUID staff, UUID ticket) {
        Conversation c = read(ticket, staff);
        List<String> priorities = Arrays.stream(Priority.values()).map(Enum::name).toList();
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        fields.put("category", AiSchema.oneOf(c.of().categories()));
        fields.put("priority", AiSchema.oneOf(priorities));
        Work work = begin(staff, AiFeature.SUPPORT_TRIAGE, AiStep.SUPPORT_TRIAGE);
        Sorted s = ask(work, "Đề nghị nhóm vấn đề và mức ưu tiên cho yêu cầu.", TRIAGE_OUTPUT, new TriageData(c.of().authorRole()), c, fields,
                text -> required(AiAnswer.read(json, text, Sorted.class, x -> priorities.contains(x.priority()))));
        return new Triage(c.of().categories().contains(s.category()) ? s.category() : null, Priority.valueOf(s.priority()), work.simulated());
    }

    /** A text for the form in which staff write an entry; saving and publishing it follow the rules of care-service. */
    FaqDraft faq(UUID staff, UUID ticket) {
        Conversation c = read(ticket, staff);
        if (!Set.of("RESOLVED", "CLOSED").contains(c.of().status())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS", "Chỉ soạn FAQ từ yêu cầu đã giải quyết");
        }
        List<Shown> shown = shown(knowledge.find(c.questions(), MAX_SOURCES));
        Map<String, Map<String, Object>> fields = AiSchema.fields();
        for (String name : List.of("question", "answer", "tags")) fields.put(name, AiSchema.TEXT);
        Work work = begin(staff, AiFeature.SUPPORT_FAQ, AiStep.SUPPORT_FAQ);
        Faq f = ask(work, "Viết một mục câu hỏi thường gặp từ yêu cầu đã giải quyết.", FAQ_OUTPUT, new FaqData(c.of().category(), shown), c, fields, text -> {
            Faq a = required(AiAnswer.read(json, text, Faq.class, x -> fits(x.question(), MAX_QUESTION) && fits(x.answer(), MAX_TEXT)));
            String all = a.question() + "\n" + a.answer();
            requireKnownNumbers(all, shown.stream().map(s -> s.title() + " " + s.text()));
            if (c.said("USER").stream().flatMap(t -> Arrays.stream(SENTENCE.split(t))).anyMatch(s -> s.length() >= COPIED && all.contains(s.strip()))) {
                throw new AiFailure(Kind.BAD_FORMAT, "Bản nháp chép lại hội thoại");
            }
            return a;
        });
        String tags = f.tags() == null ? "" : f.tags().strip();
        return new FaqDraft(f.question().strip(), f.answer().strip(), tags.length() > MAX_TAGS ? "" : tags, work.simulated());
    }

    /** Before a use is taken: 403 for whoever is not in charge. The newest messages count most when there are too many. */
    private Conversation read(UUID ticket, UUID staff) {
        Transcript t = clients.transcript(ticket, staff);
        List<Words> lines = new ArrayList<>();
        int room = MAX_CONVERSATION;
        for (Words w : t.messages().reversed()) {
            String text = PiiMasker.maskSupport(w.text(), t.authorName());
            room -= text.length();
            if (room < 0) break;
            lines.addFirst(new Words(SPEAKER.getOrDefault(w.role(), "USER"), text));
        }
        return new Conversation(t, lines);
    }

    private Work begin(UUID staff, AiFeature feature, AiStep step) { return ai.begin(UUID.randomUUID(), staff, ROLE, feature, step, 1); }

    /** The conversation goes as the message, in JSON, so that nobody can write a line in another's name. */
    private <T extends AiAnswer> T ask(Work work, String task, String output, Object data, Conversation c, Map<String, Map<String, Object>> fields, Function<String, T> read) {
        T answer = ai.answer(work, new Ask(STAFF + "\n" + task, output, data, json.writeValueAsString(c.lines()), AiSchema.answer(fields)), ONE_CALL, read);
        ai.finish(work, true); // a refusal counts too, as for the assistant
        return answer;
    }

    private static List<Shown> shown(List<Found> found) {
        return IntStream.range(0, found.size()).mapToObj(i -> new Shown("s" + (i + 1), found.get(i).title(), found.get(i).text())).toList();
    }

    private static boolean fits(String text, int max) { return text != null && !text.isBlank() && text.length() <= max; }

    /** For work that has no reason to be refused. */
    private static <A extends AiAnswer> A required(A answer) {
        if (answer.refused()) throw new AiFailure(Kind.BAD_FORMAT, "Mô hình từ chối một việc trong phạm vi");
        return answer;
    }

    /** Amounts, deadlines and codes are never the model's own. */
    private static void requireKnownNumbers(String text, Stream<String> from) {
        Set<String> known = from.flatMap(SupportWriter::numbers).collect(Collectors.toSet());
        if (!numbers(text).allMatch(known::contains)) throw new AiFailure(Kind.BAD_FORMAT, "Câu trả lời nêu con số không có trong nguồn");
    }

    private static Stream<String> numbers(String text) { return NUMBER.matcher(text).results().map(MatchResult::group); }
}
