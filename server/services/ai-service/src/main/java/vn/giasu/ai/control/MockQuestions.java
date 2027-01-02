package vn.giasu.ai.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sample questions for a demo: Maths from templates with the answer worked out, English from a verb table, a plain placeholder for the rest. */
final class MockQuestions {
    static final String MARK = "[Mock] ";

    /** options: the right one first. */
    private record Sample(String content, List<String> options, String explanation) {}

    private interface Template { Sample make(Random r, int difficulty); }

    /** Right-angled triangles with whole sides. */
    private static final int[][] TRIANGLES = {{3, 4, 5}, {5, 12, 13}, {8, 15, 17}, {7, 24, 25}, {20, 21, 29}, {9, 40, 41}};
    /** Four different forms each: base, he/she, past, participle; then what follows. */
    private static final String[][] VERBS = {{"go", "goes", "went", "gone", "to the library"}, {"write", "writes", "wrote", "written", "a letter"},
            {"take", "takes", "took", "taken", "the bus"}, {"eat", "eats", "ate", "eaten", "breakfast at home"}, {"see", "sees", "saw", "seen", "a film"},
            {"speak", "speaks", "spoke", "spoken", "English"}, {"ride", "rides", "rode", "ridden", "a bike"}, {"wear", "wears", "wore", "worn", "a uniform"},
            {"draw", "draws", "drew", "drawn", "a picture"}, {"sing", "sings", "sang", "sung", "a song"}};
    private static final String[] NAMES = {"Lan", "Minh", "My sister", "Her brother", "Peter", "The teacher", "Nam", "His friend"};

    /** What the latest questions are, by content, with their right option: the mock is asked to solve what it has just written. */
    private static final Map<String, String> WRITTEN = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) { return size() > 2000; }
    });

    /** By a word in the topic's name; the first match wins. */
    private static final Map<String, Template> MATHS = new LinkedHashMap<>();

    static {
        MATHS.put("hệ phương trình", (r, d) -> {
            int y = 1 + r.nextInt(6 * d), x = y + 1 + r.nextInt(6 * d);
            return new Sample("Hệ phương trình $\\begin{cases} x + y = " + (x + y) + " \\\\ x - y = " + (x - y) + " \\end{cases}$ có nghiệm $(x; y)$ là",
                    List.of(pair(x, y), pair(y, x), pair(x + 1, y), pair(x, y + 1)),
                    "Cộng hai vế: $2x = " + 2 * x + "$ nên $x = " + x + "$, suy ra $y = " + y + "$.");
        });
        MATHS.put("căn", (r, d) -> {
            int a = pick(r, 4, 8, 9, 11, 12, 13, 14, 15) + 10 * (d - 1), b = pick(r, 2, 3, 5, 6, 7, 10);
            return new Sample("Rút gọn $\\sqrt{" + a * a * b + "}$ được kết quả là",
                    List.of(root(a, b), root(b, a), root(a * a, b), "$" + a * b + "$"), "$" + a * a * b + " = " + a + "^2 \\cdot " + b + "$ nên kết quả là " + root(a, b) + ".");
        });
        MATHS.put("bậc hai|biểu thức", (r, d) -> {
            int p = 2 + r.nextInt(3 * d), q = p + 1 + r.nextInt(4 * d);
            return new Sample("Phương trình $x^2 - " + (p + q) + "x + " + p * q + " = 0$ có hai nghiệm là",
                    List.of(roots(p, q), roots(-p, -q), roots(1, p * q), roots(-1, -p * q)),
                    "Tổng hai nghiệm là $" + (p + q) + "$, tích là $" + p * q + "$ nên hai nghiệm là " + roots(p, q) + ".");
        });
        MATHS.put("đạo hàm|khảo sát", (r, d) -> {
            int a = 1 + r.nextInt(3 * d), b = 1 + r.nextInt(9), x = 1 + r.nextInt(2 * d);
            return number("Cho $f(x) = " + (a == 1 ? "" : a) + "x^2 + " + b + "x$. Giá trị $f'(" + x + ")$ là", 2 * a * x + b,
                    "$f'(x) = " + 2 * a + "x + " + b + "$, thay $x = " + x + "$ được $" + (2 * a * x + b) + "$.", a * x * x + b * x, 2 * a * x, a * x + b);
        });
        MATHS.put("tích phân|nguyên hàm", (r, d) -> {
            int m = r.nextInt(4), n = m + 1 + r.nextInt(4 * d);
            return number("Giá trị của $\\int_{" + m + "}^{" + n + "} 2x \\, dx$ là", n * n - m * m,
                    "Một nguyên hàm của $2x$ là $x^2$ nên tích phân bằng $" + n + "^2 - " + m + "^2 = " + (n * n - m * m) + "$.", n - m, 2 * (n - m), n * n + m * m + 1);
        });
        MATHS.put("lượng giác", (r, d) -> {
            int[] t = TRIANGLES[r.nextInt(TRIANGLES.length)];
            boolean swap = r.nextBoolean(), tan = r.nextBoolean();
            int a = swap ? t[1] : t[0], b = swap ? t[0] : t[1], c = t[2];
            return new Sample("Cho góc nhọn $\\alpha$ có $\\sin\\alpha = " + frac(a, c) + "$. Giá trị của $\\" + (tan ? "tan" : "cos") + "\\alpha$ là",
                    tan ? List.of("$" + frac(a, b) + "$", "$" + frac(b, a) + "$", "$" + frac(b, c) + "$", "$" + frac(c, a) + "$")
                            : List.of("$" + frac(b, c) + "$", "$" + frac(a, b) + "$", "$" + frac(b, a) + "$", "$" + frac(c, b) + "$"),
                    "$\\cos\\alpha = \\sqrt{1 - \\sin^2\\alpha} = " + frac(b, c) + "$ và $\\tan\\alpha = " + frac(a, b) + "$.");
        });
        MATHS.put("không gian", (r, d) -> {
            int a = 2 + r.nextInt(4 * d), b = 2 + r.nextInt(4 * d), c = 2 + r.nextInt(6);
            return number("Hình hộp chữ nhật có ba kích thước $" + a + "$ cm, $" + b + "$ cm, $" + c + "$ cm. Thể tích tính bằng cm³ là", a * b * c,
                    "Thể tích bằng tích ba kích thước: $" + a + " \\cdot " + b + " \\cdot " + c + " = " + a * b * c + "$.", a + b + c, 2 * (a * b + b * c + c * a), a * b);
        });
        MATHS.put("hàm số|đồ thị|tọa độ", (r, d) -> {
            int a = 2 + r.nextInt(3 * d), b = 1 + r.nextInt(9), x = 2 + r.nextInt(4 * d);
            return number("Cho hàm số $y = " + a + "x + " + b + "$. Khi $x = " + x + "$ thì $y$ bằng", a * x + b,
                    "$y = " + a + " \\cdot " + x + " + " + b + " = " + (a * x + b) + "$.", a * x - b, a + x + b, a * (x + b));
        });
        MATHS.put("xác suất|thống kê|tổ hợp", (r, d) -> {
            int red = 2 + r.nextInt(5 * d), blue = red + 1 + r.nextInt(5 * d);
            return new Sample("Một hộp có " + red + " bi đỏ và " + blue + " bi xanh cùng cỡ. Lấy ngẫu nhiên một viên, xác suất lấy được bi đỏ là",
                    List.of("$" + frac(red, red + blue) + "$", "$" + frac(blue, red + blue) + "$", "$" + frac(red, blue) + "$", "$" + frac(1, red + blue) + "$"),
                    "Có $" + red + "$ kết quả thuận lợi trong $" + (red + blue) + "$ kết quả nên xác suất là $" + frac(red, red + blue) + "$.");
        });
        MATHS.put("mũ|lôgarit", (r, d) -> {
            int a = pick(r, 2, 3, 5, 7), k = 2 + r.nextInt(3), m = 2 + r.nextInt(9 * d);
            return number("Giá trị của $\\log_{" + a + "} " + a + "^{" + k + "} + " + m + "$ là", k + m,
                    "$\\log_{" + a + "} " + a + "^{" + k + "} = " + k + "$ nên kết quả là $" + (k + m) + "$.", a * k + m, k * m, a + m);
        });
        MATHS.put("phân số", (r, d) -> {
            int b = pick(r, 7, 11, 13, 17), x = 1 + r.nextInt(b / 2), y = 1 + r.nextInt(b / 2) + b * (d - 1);
            return new Sample("Kết quả của $" + frac(x, b) + " + " + frac(y, b) + "$ là",
                    List.of("$" + frac(x + y, b) + "$", "$" + frac(x + y, 2 * b) + "$", "$" + frac(x + y + 1, b) + "$", "$" + frac(x * y, b * b) + "$"),
                    "Cùng mẫu số nên cộng tử số: $" + x + " + " + y + " = " + (x + y) + "$, giữ nguyên mẫu số $" + b + "$.");
        });
        MATHS.put("tam giác|đường tròn|hình học", (r, d) -> {
            int[] t = TRIANGLES[r.nextInt(TRIANGLES.length)];
            int k = d + r.nextInt(4);
            return number("Tam giác vuông có hai cạnh góc vuông dài $" + t[0] * k + "$ cm và $" + t[1] * k + "$ cm. Cạnh huyền dài bao nhiêu cm?", t[2] * k,
                    "Theo định lí Pythagore: $\\sqrt{" + t[0] * k + "^2 + " + t[1] * k + "^2} = " + t[2] * k + "$.", (t[0] + t[1]) * k, t[2] * k + 1, (t[1] - t[0]) * k);
        });
    }

    private MockQuestions() {}

    /** oneShort: one question fewer than asked, to show how a partial result looks. */
    static String write(JsonNode data, boolean oneShort) {
        Random r = new Random();
        List<Map<String, Object>> questions = new ArrayList<>();
        Set<String> used = new HashSet<>();
        data.path("avoid").forEach(a -> used.add(a.stringValue().replace(MARK, "")));
        for (JsonNode cell : data.path("questions")) {
            for (int i = 0; i < cell.path("count").intValue(); i++) {
                questions.add(question(r, data, cell.path("topic").stringValue(), cell.path("difficulty").intValue(), used));
            }
        }
        if (oneShort) questions.removeLast();
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "questions", questions));
    }

    /** As {@link #write}, but nothing at all for a topic without a pattern of its own: a sum is not like a question about a poem. */
    static String similar(JsonNode data, boolean oneShort) {
        String topic = data.path("topics").path(0).path("name").asString("");
        boolean known = switch (data.path("subject").asString("")) { case "ANH" -> true; case "TOAN" -> template(topic) != null; default -> false; };
        return known ? write(data, oneShort) : "{\"refusal\":\"NONE\",\"questions\":[]}";
    }

    /** Null when no pattern fits the name. */
    private static Template template(String topic) {
        return MATHS.entrySet().stream().filter(e -> topic.toLowerCase(Locale.ROOT).matches(".*(" + e.getKey() + ").*")).map(Map.Entry::getValue).findFirst().orElse(null);
    }

    /** -1 for a question that is not its own. */
    static String solve(JsonNode data) {
        List<Map<String, Object>> answers = data.path("questions").valueStream().<Map<String, Object>>map(q -> Map.of("ref", q.path("ref").stringValue(),
                "correct", q.path("options").valueStream().map(JsonNode::stringValue).toList().indexOf(WRITTEN.get(q.path("content").stringValue())))).toList();
        return JsonMapper.shared().writeValueAsString(Map.of("refusal", "NONE", "answers", answers));
    }

    /** topic: its code. used: contents that must not come again; the new one is added. */
    static Map<String, Object> question(Random r, JsonNode data, String topic, int difficulty, Set<String> used) {
        String subject = data.path("subject").asString("");
        String name = data.path("topics").valueStream().filter(t -> topic.equals(t.path("code").stringValue())).map(t -> t.path("name").stringValue()).findFirst().orElse(topic);
        Sample s = sample(r, subject, name, difficulty);
        for (int tries = 0; tries < 20 && used.contains(s.content()); tries++) s = sample(r, subject, name, difficulty);
        used.add(s.content());
        List<String> options = new ArrayList<>(s.options());
        Collections.shuffle(options, r);
        WRITTEN.put(MARK + s.content(), s.options().getFirst());
        return Map.of("content", MARK + s.content(), "options", options, "correct", options.indexOf(s.options().getFirst()),
                "explanation", s.explanation(), "topic", topic, "difficulty", difficulty);
    }

    private static Sample sample(Random r, String subject, String topic, int difficulty) {
        return switch (subject) {
            case "TOAN" -> Objects.requireNonNullElse(template(topic), (Template) MockQuestions::shop).make(r, difficulty);
            case "ANH" -> english(r, difficulty);
            default -> new Sample("Câu mẫu số " + (1000 + r.nextInt(9000)) + " về chủ đề \"" + topic + "\". Phương án nào được đánh dấu là đúng?",
                    List.of("Phương án đúng", "Phương án sai thứ nhất", "Phương án sai thứ hai", "Phương án sai thứ ba"),
                    "Đây là câu mẫu để thử luồng soạn đề, chưa có nội dung môn học.");
        };
    }

    private static Sample shop(Random r, int d) {
        int a = 3 + r.nextInt(6 * d), b = 5 + r.nextInt(10 * d), c = 1 + r.nextInt(9);
        return number("Một cửa hàng có " + a + " hộp bút, mỗi hộp " + b + " chiếc. Sau khi bán " + c + " chiếc, cửa hàng còn lại bao nhiêu chiếc?", a * b - c,
                "Lúc đầu có $" + a + " \\cdot " + b + " = " + a * b + "$ chiếc, còn lại $" + a * b + " - " + c + " = " + (a * b - c) + "$ chiếc.",
                a * b + c, a * b, a + b - c);
    }

    private static Sample english(Random r, int difficulty) {
        String[] v = VERBS[r.nextInt(VERBS.length)];
        String name = NAMES[r.nextInt(NAMES.length)];
        String right = v[difficulty];
        List<String> options = new ArrayList<>(List.of(right));
        for (int i = 0; i < 4; i++) if (!v[i].equals(right)) options.add(v[i]);
        return switch (difficulty) {
            case 1 -> new Sample(name + " ______ " + v[4] + " every day.", options, "\"every day\" đi với thì hiện tại đơn, chủ ngữ số ít nên dùng \"" + right + "\".");
            case 2 -> new Sample(name + " ______ " + v[4] + " yesterday.", options, "\"yesterday\" đi với thì quá khứ đơn nên dùng \"" + right + "\".");
            default -> new Sample(name + " has already ______ " + v[4] + ".", options, "Sau \"has already\" là quá khứ phân từ: \"" + right + "\".");
        };
    }

    /** Wrong answers that happen to equal the right one or each other are replaced by its neighbours. */
    private static Sample number(String content, int right, String explanation, int... wrong) {
        Set<Integer> values = new LinkedHashSet<>(List.of(right));
        for (int w : wrong) values.add(w);
        for (int next = right + 1; values.size() < 4; next++) values.add(next);
        return new Sample(content, values.stream().map(v -> "$" + v + "$").toList(), explanation);
    }

    private static int pick(Random r, int... values) { return values[r.nextInt(values.length)]; }

    private static String pair(int x, int y) { return "$(" + x + "; " + y + ")$"; }

    private static String root(int a, int b) { return "$" + a + "\\sqrt{" + b + "}$"; }

    private static String roots(int p, int q) { return "$" + p + "$ và $" + q + "$"; }

    private static String frac(int a, int b) { return "\\frac{" + a + "}{" + b + "}"; }
}
