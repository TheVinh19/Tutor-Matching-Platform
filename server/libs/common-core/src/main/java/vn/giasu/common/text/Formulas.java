package vn.giasu.common.text;

/** Formulas in texts people and models write. */
public final class Formulas {
    private Formulas() {}

    /**
     * Why the text cannot be drawn, or null. Formulas stand between two dollar signs; a backslash makes the next character plain,
     * so \$ is a price and \{ a set. The web draws text by the same rule (lib/math.ts).
     */
    public static String problem(String text) {
        if (text.chars().anyMatch(c -> c < ' ' && c != '\n' && c != '\r' && c != '\t')) return "có ký tự lạ";
        boolean inside = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') i++;
            else if (c == '$') {
                if (depth != 0) return "ngoặc nhọn không khớp";
                inside = !inside;
            } else if (inside && c == '{') depth++;
            else if (inside && c == '}' && --depth < 0) return "ngoặc nhọn không khớp";
        }
        return inside ? "thiếu dấu $" : null;
    }
}
