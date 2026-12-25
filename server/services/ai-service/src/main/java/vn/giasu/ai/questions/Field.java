package vn.giasu.ai.questions;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import vn.giasu.ai.control.AiSchema;

/** The parts of a question as a model writes them: the rule it is given for each, and the place in the schema. */
enum Field {
    CONTENT("nội dung câu hỏi. Công thức viết bằng LaTeX, đặt giữa hai dấu $.", AiSchema.TEXT),
    OPTIONS("đúng 4 phương án khác nhau, không ghi chữ cái ở đầu, không dùng kiểu \"Tất cả đáp án trên\".", AiSchema.listOf(AiSchema.TEXT)),
    CORRECT("vị trí của phương án đúng, từ 0 đến 3. Chỉ có một phương án đúng, vị trí thay đổi giữa các câu.", AiSchema.oneOf(List.of(0, 1, 2, 3))),
    EXPLANATION("lời giải ngắn, nêu cách làm và kết quả, không nhắc chữ cái hay vị trí của phương án.", AiSchema.TEXT),
    /** One of the codes sent along, so its schema differs for every request. */
    TOPIC("mã chủ đề trong dữ liệu.", null),
    DIFFICULTY("1 là dễ, 2 là trung bình, 3 là khó.", AiSchema.oneOf(List.of(1, 2, 3)));

    private final String rule;
    private final Map<String, Object> schema;

    Field(String rule, Map<String, Object> schema) {
        this.rule = rule;
        this.schema = schema;
    }

    private String key() { return name().toLowerCase(Locale.ROOT); }

    static String rules(Collection<Field> fields) { return fields.stream().map(f -> "- " + f.key() + ": " + f.rule + "\n").collect(Collectors.joining()); }

    static Map<String, Map<String, Object>> schemas(Collection<Field> fields, List<String> topics) {
        Map<String, Map<String, Object>> schemas = AiSchema.fields();
        for (Field f : fields) schemas.put(f.key(), f == TOPIC ? AiSchema.oneOf(topics) : f.schema);
        return schemas;
    }
}
