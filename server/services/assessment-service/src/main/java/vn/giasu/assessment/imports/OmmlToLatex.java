package vn.giasu.assessment.imports;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import vn.giasu.assessment.imports.Ooxml.Node;
import vn.giasu.common.text.Formulas;

/** A formula of Word as LaTeX that KaTeX draws. One part it does not know and there is no result: a formula that lacks a part is worse than none. */
final class OmmlToLatex {
    private static final class Unknown extends RuntimeException {
        Unknown() { super(null, null, false, false); }
    }

    private static final Map<String, String> NARY = Map.ofEntries(Map.entry("∑", "\\sum"), Map.entry("∏", "\\prod"), Map.entry("∐", "\\coprod"), Map.entry("∫", "\\int"),
            Map.entry("∬", "\\iint"), Map.entry("∭", "\\iiint"), Map.entry("∮", "\\oint"), Map.entry("⋃", "\\bigcup"), Map.entry("⋂", "\\bigcap"), Map.entry("⋁", "\\bigvee"),
            Map.entry("⋀", "\\bigwedge"));
    private static final Map<String, String> FENCES = Map.ofEntries(Map.entry("", "."), Map.entry("(", "("), Map.entry(")", ")"), Map.entry("[", "["), Map.entry("]", "]"),
            Map.entry("{", "\\{"), Map.entry("}", "\\}"), Map.entry("|", "|"), Map.entry("‖", "\\|"), Map.entry("⌊", "\\lfloor"), Map.entry("⌋", "\\rfloor"), Map.entry("⌈", "\\lceil"),
            Map.entry("⌉", "\\rceil"), Map.entry("⟨", "\\langle"), Map.entry("⟩", "\\rangle"), Map.entry("〈", "\\langle"), Map.entry("〉", "\\rangle"), Map.entry("/", "/"));
    private static final Map<String, String> ACCENTS = Map.ofEntries(Map.entry("\u0302", "\\widehat"), Map.entry("^", "\\widehat"), Map.entry("\u0303", "\\widetilde"), Map.entry("~", "\\widetilde"),
            Map.entry("\u0305", "\\overline"), Map.entry("\u0304", "\\overline"), Map.entry("¯", "\\overline"), Map.entry("\u20d7", "\\overrightarrow"), Map.entry("→", "\\overrightarrow"),
            Map.entry("\u20d6", "\\overleftarrow"), Map.entry("\u20e1", "\\overleftrightarrow"), Map.entry("\u0307", "\\dot"), Map.entry("\u0308", "\\ddot"), Map.entry("\u0306", "\\breve"),
            Map.entry("\u030c", "\\check"), Map.entry("\u0301", "\\acute"), Map.entry("\u0300", "\\grave"));
    private static final Map<String, String> GROUPS = Map.of("⏟", "\\underbrace", "⏞", "\\overbrace", "⏜", "\\overgroup", "⏝", "\\undergroup", "→", "\\overrightarrow", "←", "\\overleftarrow",
            "↔", "\\overleftrightarrow");
    private static final Set<String> FUNCTIONS = Set.of("sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "lim", "max", "min", "sup", "inf",
            "det", "gcd", "exp", "dim", "ker", "deg", "arg");
    private static final Set<String> SKIPPED = Set.of("w:rPr", "w:bookmarkStart", "w:bookmarkEnd", "w:proofErr", "w:del", "w:moveFrom", "w:commentRangeStart", "w:commentRangeEnd", "w:lastRenderedPageBreak");
    private static final Pattern WORDS = Pattern.compile("\\p{IsLatin}+(?:\\s+\\p{IsLatin}+)*"), WORD = Pattern.compile("[A-Za-z]+");

    private OmmlToLatex() {}

    /** Without the dollar signs. */
    static Optional<String> latex(Node math) {
        try {
            String latex = all(math).replaceAll("\\s+", " ").strip();
            return latex.isEmpty() || Formulas.problem("$" + latex + "$") != null ? Optional.empty() : Optional.of(latex);
        } catch (Unknown e) {
            return Optional.empty();
        }
    }

    private static String all(Node n) { return n == null ? "" : n.children.stream().map(OmmlToLatex::one).collect(Collectors.joining()); }

    private static String part(Node n, String name) { return "{" + all(n.child(name)) + "}"; }

    private static String one(Node n) {
        if (SKIPPED.contains(n.name) || n.name.startsWith("m:") && n.name.endsWith("Pr")) return "";
        return switch (n.name) {
            case "m:r", "w:r" -> run(n);
            case "m:oMath", "m:e", "m:box", "w:ins", "w:moveTo", "w:smartTag" -> all(n);
            case "m:f" -> fraction(n);
            case "m:rad" -> {
                String degree = on(n, "m:radPr", "m:degHide") ? "" : all(n.child("m:deg"));
                yield "\\sqrt" + (degree.isBlank() ? "" : "[{" + degree + "}]") + part(n, "m:e");
            }
            case "m:sSup" -> part(n, "m:e") + "^" + part(n, "m:sup");
            case "m:sSub" -> part(n, "m:e") + "_" + part(n, "m:sub");
            case "m:sSubSup" -> part(n, "m:e") + "_" + part(n, "m:sub") + "^" + part(n, "m:sup");
            case "m:sPre" -> "{}_" + part(n, "m:sub") + "^" + part(n, "m:sup") + part(n, "m:e");
            case "m:nary" -> {
                String sign = known(NARY, setting(n, "m:naryPr", "m:chr", "∫"));
                yield sign + ("undOvr".equals(setting(n, "m:naryPr", "m:limLoc", "")) ? "\\limits" : "") + (on(n, "m:naryPr", "m:subHide") ? "" : "_" + part(n, "m:sub"))
                        + (on(n, "m:naryPr", "m:supHide") ? "" : "^" + part(n, "m:sup")) + part(n, "m:e");
            }
            case "m:d" -> "\\left" + known(FENCES, setting(n, "m:dPr", "m:begChr", "(")) + " " + n.all("m:e").map(OmmlToLatex::all).collect(Collectors.joining(text(setting(n, "m:dPr", "m:sepChr", "|"))))
                    + " \\right" + known(FENCES, setting(n, "m:dPr", "m:endChr", ")")) + " ";
            case "m:eqArr" -> "\\begin{array}{l}" + n.all("m:e").map(e -> all(e).replace("\\&", "")).collect(Collectors.joining(" \\\\ ")) + "\\end{array}"; // & is where the lines meet
            case "m:m" -> "\\begin{matrix}" + n.all("m:mr").map(r -> r.all("m:e").map(OmmlToLatex::all).collect(Collectors.joining(" & "))).collect(Collectors.joining(" \\\\ ")) + "\\end{matrix}";
            case "m:func" -> name(n.child("m:fName")) + part(n, "m:e");
            case "m:limLow", "m:limUpp" -> {
                String base = all(n.child("m:e")).strip(), sign = n.name.equals("m:limLow") ? "_" : "^";
                yield base.matches("\\\\(lim|max|min|sup|inf|det|gcd)") ? base + sign + part(n, "m:lim") : (sign.equals("_") ? "\\underset" : "\\overset") + part(n, "m:lim") + "{" + base + "}";
            }
            case "m:acc" -> known(ACCENTS, setting(n, "m:accPr", "m:chr", "\u0302")) + part(n, "m:e");
            case "m:bar" -> ("top".equals(setting(n, "m:barPr", "m:pos", "bot")) ? "\\overline" : "\\underline") + part(n, "m:e");
            case "m:groupChr" -> known(GROUPS, setting(n, "m:groupChrPr", "m:chr", "⏟")) + part(n, "m:e");
            case "m:borderBox" -> "\\boxed" + part(n, "m:e");
            default -> throw new Unknown();
        };
    }

    private static String fraction(Node n) {
        String above = part(n, "m:num"), below = part(n, "m:den");
        return switch (setting(n, "m:fPr", "m:type", "bar")) {
            case "lin", "skw" -> above + "/" + below;
            case "noBar" -> "\\genfrac{}{}{0pt}{}" + above + below;
            default -> "\\frac" + above + below;
        };
    }

    /** The name of a function may have a limit or an exponent. */
    private static String name(Node n) {
        String name = all(n).strip();
        return WORD.matcher(name).matches() ? "\\operatorname{" + name + "}" : name;
    }

    private static String run(Node r) {
        StringBuilder out = new StringBuilder();
        boolean plain = r.child("m:rPr") != null && r.child("m:rPr").child("m:nor") != null;
        for (Node c : r.children) {
            if (c.name.equals("m:t") || c.name.equals("w:t")) out.append(plain ? words(c.text) : text(c.text));
            else if (c.name.equals("w:tab") || c.name.equals("w:br")) out.append("\\quad ");
            else if (!SKIPPED.contains(c.name) && !c.name.equals("m:rPr")) throw new Unknown();
        }
        return out.toString();
    }

    private static String words(String text) { return text.isBlank() ? "\\ " : "\\text{" + signs(text) + "}"; }

    /** Letters with an accent of Vietnamese stand for words, not for the product of variables. */
    private static String text(String raw) {
        StringBuilder out = new StringBuilder();
        String text = letters(raw);
        Matcher m = WORDS.matcher(text);
        int at = 0;
        while (m.find()) {
            out.append(signs(text.substring(at, m.start())));
            at = m.end();
            if (m.group().chars().anyMatch(c -> c > 0x7f)) out.append("\\text{ ").append(m.group()).append(" }");
            else out.append(WORD.matcher(m.group()).replaceAll(w -> Matcher.quoteReplacement(FUNCTIONS.contains(w.group()) ? "\\" + w.group() + " " : w.group())));
        }
        return out.append(signs(text.substring(at))).toString();
    }

    /** Word may store 𝑥 where x is meant, and signs nobody sees. */
    private static String letters(String s) {
        return s.codePoints().filter(c -> c < 0x2061 || c > 0x2064).filter(c -> c != 0x200b).mapToObj(Character::toString)
                .map(c -> c.codePointAt(0) >= 0x1d400 && c.codePointAt(0) <= 0x1d7ff ? Normalizer.normalize(c, Normalizer.Form.NFKC) : c).collect(Collectors.joining());
    }

    private static String signs(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '{', '}', '$', '%', '#', '&', '_' -> out.append('\\').append(c);
                case '\\' -> out.append("\\backslash ");
                case '^' -> out.append("\\wedge ");
                case '~' -> out.append("\\sim ");
                case '\u00a0' -> out.append(' ');
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String known(Map<String, String> signs, String sign) {
        String latex = signs.get(sign);
        if (latex == null) throw new Unknown();
        return latex;
    }

    /** A setting that is there without a value is an empty sign: no bracket on that side. */
    private static String setting(Node n, String group, String name, String otherwise) {
        Node set = n.child(group) == null ? null : n.child(group).child(name);
        return set == null ? otherwise : Objects.requireNonNullElse(set.val(), "");
    }

    private static boolean on(Node n, String group, String name) {
        Node set = n.child(group) == null ? null : n.child(group).child(name);
        return set != null && !List.of("0", "off", "false").contains(Objects.requireNonNullElse(set.val(), "1"));
    }
}
