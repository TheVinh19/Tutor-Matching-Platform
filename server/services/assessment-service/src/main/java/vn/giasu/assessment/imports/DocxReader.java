package vn.giasu.assessment.imports;

import static vn.giasu.assessment.imports.Ooxml.broken;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import vn.giasu.assessment.imports.Block.Kind;
import vn.giasu.assessment.imports.Block.Mark;
import vn.giasu.assessment.imports.Block.Picture;
import vn.giasu.assessment.imports.Block.Read;
import vn.giasu.assessment.imports.Block.Style;
import vn.giasu.assessment.imports.Ooxml.Node;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.text.Formulas;
import vn.giasu.common.web.PrivateFile;

/** Reads a Word file (.docx) into blocks: what it says, the numbers Word adds by itself, formulas, tables and pictures, and how the text looked. */
public final class DocxReader {
    private static final int MAX_PICTURES = 200, MAX_PICTURE = PrivateFile.MAX_BYTES, MAX_BLOCKS = 5_000, MAX_CHARS = 1_000_000;
    private static final long MAX_PIXELS = 25_000_000;
    private static final Pattern QUESTION_IN_CELL = Pattern.compile("(?iu)(câu|bài|question)\\s*\\d+\\s*[.:)]\\s*\\S.*", Pattern.DOTALL);
    /** What the tutor may have typed as LaTeX already; 5$ and 10$ are prices. */
    private static final Pattern TYPED_FORMULA = Pattern.compile("\\$([^$\\n\uFFFC]*[\\\\^_={][^$\\n\uFFFC]*)\\$");
    private static final Set<String> SKIPPED = Set.of("w:pPr", "w:rPr", "w:del", "w:moveFrom", "w:sectPr", "w:sdtPr", "w:sdtEndPr", "w:tblPr", "w:tblGrid", "w:trPr", "w:tcPr", "w:proofErr",
            "w:bookmarkStart", "w:bookmarkEnd", "w:commentRangeStart", "w:commentRangeEnd", "w:commentReference", "w:lastRenderedPageBreak", "w:softHyphen", "w:fldData", "w:permStart", "w:permEnd",
            "w:smartTagPr", "w:customXmlPr", "w:annotationRef", "w:footnoteRef", "w:endnoteRef", "Fallback");
    private static final String SYMBOL_LETTERS = "abgdezhqiklmnxoprstufcywDFGLPQSWXYJ", GREEK = "αβγδεζηθικλμνξοπρστυφχψωΔΦΓΛΠΘΣΩΞΨϑ";
    private static final Map<Integer, String> SYMBOLS = Map.ofEntries(Map.entry(0xb0, "°"), Map.entry(0xb1, "±"), Map.entry(0xa3, "≤"), Map.entry(0xb3, "≥"), Map.entry(0xb4, "×"), Map.entry(0xb8, "÷"),
            Map.entry(0xb9, "≠"), Map.entry(0xbb, "≈"), Map.entry(0xa5, "∞"), Map.entry(0xae, "→"), Map.entry(0xac, "←"), Map.entry(0xab, "↔"), Map.entry(0xde, "⇒"), Map.entry(0xdb, "⇔"),
            Map.entry(0xce, "∈"), Map.entry(0xcf, "∉"), Map.entry(0xc7, "∩"), Map.entry(0xc8, "∪"), Map.entry(0xcc, "⊂"), Map.entry(0xc6, "∅"), Map.entry(0xd0, "∠"), Map.entry(0x5e, "⊥"),
            Map.entry(0xd7, "⋅"), Map.entry(0xb7, "•"), Map.entry(0x2d, "−"), Map.entry(0x2b, "+"), Map.entry(0x3d, "="));

    /** How a run looks; raised: 1 above, -1 below the line. */
    private record Look(boolean bold, boolean underline, boolean color, boolean highlight, boolean caps, int raised) {
        static final Look PLAIN = new Look(false, false, false, false, false, 0);

        /** With these settings over it. */
        Look with(Node rPr) {
            if (rPr == null) return this;
            String color = rPr.val("w:color"), fill = rPr.child("w:shd") == null ? null : rPr.child("w:shd").attributes.get("fill"), mark = rPr.val("w:highlight"), at = rPr.val("w:vertAlign");
            boolean filled = fill == null ? highlight && mark == null : !fill.equalsIgnoreCase("auto") && !fill.equalsIgnoreCase("FFFFFF");
            return new Look(on(rPr, "w:b", bold), rPr.child("w:u") == null ? underline : !"none".equals(rPr.val("w:u")),
                    color == null ? this.color : !color.equalsIgnoreCase("auto") && !color.equals("000000"), filled || mark != null && !mark.equals("none"), on(rPr, "w:caps", caps),
                    at == null ? raised : at.equals("superscript") ? 1 : at.equals("subscript") ? -1 : 0);
        }

        private static boolean on(Node rPr, String name, boolean otherwise) {
            Node set = rPr.child(name);
            return set == null ? otherwise : set.val() == null || !Set.of("0", "false", "off", "none").contains(set.val());
        }

        Set<Style> styles() {
            Set<Style> s = EnumSet.noneOf(Style.class);
            if (bold) s.add(Style.BOLD);
            if (underline) s.add(Style.UNDERLINE);
            if (color) s.add(Style.COLOR);
            if (highlight) s.add(Style.HIGHLIGHT);
            return s;
        }
    }

    /** rich: written in the syntax already, such as a formula or a picture. */
    private record Piece(String text, boolean rich, Look look) {}
    private record Text(String text, List<Mark> marks) {
        boolean empty() { return text.isBlank(); }
    }
    /** A paragraph with what could not be read of it, and the text boxes that hang on it. */
    private record Paragraph(int no, Text text, boolean pictures, Set<String> lost, List<Node> boxes) {}

    private final byte[] file;
    private final Map<String, Node> styles = new HashMap<>();
    private final Map<String, String> parts = new HashMap<>(); // of the document by relation: the name in the archive, empty when it is somewhere else
    private final Map<String, String> pictures = new LinkedHashMap<>(); // by name in the archive: what the text calls it
    private final Set<String> unusable = new HashSet<>();
    private final Map<String, byte[]> media = new HashMap<>();
    private final List<Block> blocks = new ArrayList<>();
    private final DocxNumbers numbers;
    private Look base = Look.PLAIN;
    private String normal; // the style of a paragraph that names none
    private int paragraphs, tables, chars;

    private DocxReader(byte[] file) {
        this.file = file;
        Map<String, byte[]> xml = Ooxml.parts(file, Set.of("word/document.xml", "word/styles.xml", "word/numbering.xml", "word/_rels/document.xml.rels")::contains, false);
        if (!xml.containsKey("word/document.xml")) throw broken("tệp không có nội dung");
        Node look = Ooxml.tree(xml.get("word/styles.xml")), links = Ooxml.tree(xml.get("word/_rels/document.xml.rels"));
        if (look != null) {
            look.all("w:style").forEach(s -> {
                styles.put(s.attributes.get("styleId"), s);
                if ("paragraph".equals(s.attributes.get("type")) && Set.of("1", "true").contains(s.attributes.getOrDefault("default", ""))) normal = s.attributes.get("styleId");
            });
            Node run = look.first("w:rPrDefault");
            if (run != null) base = base.with(run.child("w:rPr"));
        }
        if (links != null) {
            links.children.forEach(l -> {
                String target = Objects.requireNonNullElse(l.attributes.get("Target"), "");
                parts.put(l.attributes.get("Id"), "External".equals(l.attributes.get("TargetMode")) ? "" : target.startsWith("/") ? target.substring(1) : "word/" + target);
            });
        }
        numbers = new DocxNumbers(Ooxml.tree(xml.get("word/numbering.xml")));
        Set<String> images = parts.values().stream().filter(p -> p.startsWith("word/media/")).collect(Collectors.toSet());
        if (!images.isEmpty()) media.putAll(Ooxml.parts(file, images::contains, true));
        Ooxml.each(xml.get("word/document.xml"), "w:body", this::body);
    }

    /** 422 when the file is broken or larger inside than a real exam. */
    public static Read read(byte[] docx) {
        DocxReader r = new DocxReader(docx);
        return new Read(List.copyOf(r.blocks), r.pictures.entrySet().stream().map(p -> new Picture(UUID.fromString(p.getValue()), mime(r.media.get(p.getKey())), r.media.get(p.getKey()))).toList());
    }

    private void add(Block b) {
        chars += b.text().length();
        if (blocks.size() >= MAX_BLOCKS || chars > MAX_CHARS) throw broken("tài liệu quá dài");
        blocks.add(b);
    }

    private void body(Node n) {
        switch (n.name) {
            case "w:p" -> paragraph(n, "");
            case "w:tbl" -> table(n, "");
            case "w:altChunk" -> add(new Block("x" + blocks.size(), paragraphs, null, null, Kind.UNREADABLE, "[tài liệu nhúng]", List.of(), "tài liệu nhúng trong tệp Word"));
            default -> { if (!SKIPPED.contains(n.name)) n.children.forEach(this::body); }
        }
    }

    // ---- paragraphs ----

    /** in: the cell or text box it is in, with a point after it. */
    private void paragraph(Node p, String in) {
        Paragraph read = read(p);
        if (!read.text().empty()) add(block(in + "p" + read.no(), read));
        boxes(read, in);
    }

    private void boxes(Paragraph p, String in) {
        for (int i = 0; i < p.boxes().size(); i++) {
            String id = in + "p" + p.no() + ".b" + (i + 1) + ".";
            p.boxes().get(i).children.forEach(c -> {
                if (c.name.equals("w:p")) paragraph(c, id);
                else if (c.name.equals("w:tbl")) table(c, id);
            });
        }
    }

    private static Block block(String id, Paragraph p) {
        Kind kind = !p.lost().isEmpty() ? Kind.UNREADABLE : p.pictures() && p.text().text().replaceAll("!\\[(?:[^\\]\\\\]|\\\\.)*]\\(file:[^)]*\\)", "").isBlank() ? Kind.IMAGE : Kind.TEXT;
        return new Block(id, p.no(), null, null, kind, p.text().text(), p.text().marks(), p.lost().isEmpty() ? null : String.join(", ", p.lost()));
    }

    private Paragraph read(Node p) {
        int no = ++paragraphs;
        Node settings = p.child("w:pPr");
        String style = settings == null || settings.val("w:pStyle") == null ? normal : settings.val("w:pStyle");
        Look look = styled(base, style);
        Runs runs = new Runs();
        p.children.forEach(c -> runs.add(c, look));
        runs.end();
        Text text = written(runs.pieces);
        String label = label(settings, style);
        if (!text.empty() && !label.isEmpty()) {
            text = new Text(label + text.text(), text.marks().stream().map(m -> new Mark(m.from() + label.length(), m.to() + label.length(), m.style())).toList());
        }
        return new Paragraph(no, text, runs.picture, runs.lost, runs.boxes);
    }

    private Look styled(Look look, String style) {
        List<Node> chain = new ArrayList<>();
        for (Node s = styles.get(style); s != null && chain.size() < 20; s = styles.get(s.val("w:basedOn"))) chain.add(s);
        for (Node s : chain.reversed()) look = look.with(s.child("w:rPr"));
        return look;
    }

    /** The list of a paragraph may come from its style. */
    private String label(Node settings, String style) {
        Node own = settings == null ? null : settings.child("w:numPr");
        String list = own == null ? null : own.val("w:numId"), level = own == null ? null : own.val("w:ilvl");
        int tries = 0;
        for (Node s = styles.get(style); list == null && s != null && tries++ < 20; s = styles.get(s.val("w:basedOn"))) {
            Node inherited = s.child("w:pPr") == null ? null : s.child("w:pPr").child("w:numPr");
            if (inherited == null || inherited.val("w:numId") == null) continue;
            list = inherited.val("w:numId");
            if (level == null) level = inherited.val("w:ilvl") == null ? String.valueOf(numbers.levelOf(list, s.attributes.get("styleId"))) : inherited.val("w:ilvl");
        }
        return list == null || list.equals("0") ? "" : numbers.next(list, DocxNumbers.level(level));
    }

    /** Collects the runs of one paragraph. */
    private final class Runs {
        final List<Piece> pieces = new ArrayList<>();
        final Set<String> lost = new LinkedHashSet<>();
        final List<Node> boxes = new ArrayList<>();
        final StringBuilder field = new StringBuilder();
        boolean picture;

        void add(Node n, Look look) {
            switch (n.name) {
                case "w:r" -> {
                    Node own = n.child("w:rPr");
                    String style = own == null ? null : own.val("w:rStyle");
                    Look mine = (style == null ? look : styled(look, style)).with(own);
                    n.children.forEach(c -> add(c, mine));
                }
                case "w:t" -> text(look.caps() ? n.text.toUpperCase() : n.text, look);
                case "w:tab", "w:ptab" -> text("\t", look);
                case "w:br", "w:cr" -> text(n.attributes.containsKey("type") && !n.attributes.get("type").equals("textWrapping") ? "" : "\n", look);
                case "w:noBreakHyphen" -> text("-", look);
                case "w:sym" -> symbol(n, look);
                case "m:oMath" -> OmmlToLatex.latex(n).ifPresentOrElse(f -> pieces.add(new Piece("$" + f + "$", true, look.with(n.first("w:rPr")))), () -> lost("công thức", "công thức có phần chưa đọc được"));
                case "m:oMathPara" -> n.all("m:oMath").forEach(m -> add(m, look));
                case "w:instrText" -> field.append(n.text);
                case "w:fldChar" -> { if (!"begin".equals(n.attributes.get("fldCharType"))) end(); }
                case "w:object" -> {
                    Node ole = n.first("OLEObject");
                    boolean math = ole != null && Objects.requireNonNullElse(ole.attributes.get("ProgID"), "").startsWith("Equation");
                    lost(math ? "công thức" : "đối tượng nhúng", math ? "công thức MathType hoặc Equation 3.0" : "đối tượng nhúng");
                }
                case "w:drawing", "w:pict" -> drawing(n);
                case "w:footnoteReference", "w:endnoteReference" -> lost("chú thích", "chú thích cuối trang");
                case "AlternateContent" -> n.all("Choice").findFirst().ifPresent(c -> c.children.forEach(x -> add(x, look)));
                default -> { if (!SKIPPED.contains(n.name)) n.children.forEach(c -> add(c, look)); }
            }
        }

        /** A formula of Word 2003 is a field, and nothing else in the text says so. */
        void end() {
            if (field.toString().strip().toUpperCase().startsWith("EQ ")) lost("công thức", "công thức kiểu trường EQ");
            field.setLength(0);
        }

        private void text(String s, Look look) { if (!s.isEmpty()) pieces.add(new Piece(s, false, look)); }

        private void lost(String what, String why) {
            lost.add(why);
            pieces.add(new Piece("[" + what + "]", true, Look.PLAIN));
        }

        private void symbol(Node n, Look look) {
            int code;
            try {
                code = Integer.parseInt(n.attributes.getOrDefault("char", ""), 16) & 0xff;
            } catch (NumberFormatException e) {
                code = 0;
            }
            int letter = SYMBOL_LETTERS.indexOf(code);
            String sign = !"Symbol".equals(n.attributes.get("font")) ? null : letter >= 0 ? GREEK.substring(letter, letter + 1) : SYMBOLS.get(code);
            if (sign == null) lost("ký hiệu", "ký hiệu của phông " + n.attributes.get("font"));
            else text(sign, look);
        }

        private void drawing(Node n) {
            Node box = n.first("w:txbxContent"), chart = n.first("chart"), art = n.first("relIds");
            if (box != null) texts(n);
            else if (chart != null) lost("biểu đồ", "biểu đồ của Word");
            else if (art != null) lost("sơ đồ", "sơ đồ SmartArt");
            List<String> names = new ArrayList<>();
            images(n, names);
            Node about = n.first("docPr");
            for (String name : names) picture(name, about == null ? null : about.attributes.get("descr"));
            if (box == null && chart == null && art == null && names.isEmpty()) lost("hình vẽ", "hình vẽ bằng công cụ của Word");
        }

        private void texts(Node n) {
            for (Node c : n.children) {
                if (c.name.equals("w:txbxContent")) boxes.add(c);
                else if (!c.name.equals("Fallback")) texts(c);
            }
        }

        private void images(Node n, List<String> found) {
            for (Node c : n.children) {
                String id = c.name.equals("blip") ? c.attributes.getOrDefault("embed", c.attributes.get("link")) : c.name.equals("imagedata") ? c.attributes.get("id") : null;
                if (id != null) found.add(parts.getOrDefault(id, ""));
                else if (!c.name.equals("w:txbxContent") && !c.name.equals("Fallback")) images(c, found);
            }
        }

        private void picture(String name, String alt) {
            byte[] data = media.get(name);
            if (data == null || unusable.contains(name) || !pictures.containsKey(name) && !usable(data)) {
                unusable.add(name);
                String kind = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toUpperCase() : "";
                lost("ảnh", data == null ? "ảnh không nằm trong tệp" : "ảnh " + (!Set.of("PNG", "JPG", "JPEG").contains(kind) ? kind : data.length > MAX_PICTURE ? "nặng hơn 10 MB" : "hỏng"));
                return;
            }
            if (!pictures.containsKey(name) && pictures.size() >= MAX_PICTURES) throw broken("tài liệu có hơn " + MAX_PICTURES + " ảnh");
            String id = pictures.computeIfAbsent(name, k -> UUID.nameUUIDFromBytes(k.getBytes(StandardCharsets.UTF_8)).toString());
            String said = alt == null ? "" : alt.lines().findFirst().orElse("").strip();
            pieces.add(new Piece("![" + said.replaceAll("([\\\\\\[\\]])", "\\\\$1") + "](file:" + id + ")", true, Look.PLAIN));
            picture = true;
        }
    }

    private static String mime(byte[] data) { return data.length > 8 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xd8 ? "image/jpeg" : data.length > 8 && (data[0] & 0xff) == 0x89 && data[1] == 'P' ? "image/png" : null; }

    /** From the header, before any pixel is unpacked: a small file can claim a picture that fills the memory. */
    private static boolean usable(byte[] data) {
        if (mime(data) == null || data.length > MAX_PICTURE) return false;
        Iterator<ImageReader> readers = ImageIO.getImageReadersByMIMEType(mime(data));
        ImageReader reader = readers.next();
        try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            reader.setInput(in, true, true);
            if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) throw broken("có ảnh quá lớn, tối đa 25 triệu điểm ảnh");
            return true;
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
            return false;
        } finally {
            reader.dispose();
        }
    }

    // ---- tables ----

    private record Cell(List<Node> content, List<Paragraph> paragraphs, int span) {}

    private void table(Node t, String in) {
        String id = in + "t" + (++tables);
        int first = paragraphs + 1;
        boolean nested = t.all("w:tr").flatMap(r -> r.all("w:tc")).anyMatch(c -> c.holds("w:tbl"));
        List<List<Cell>> rows = new ArrayList<>();
        if (!nested) {
            rows(t).forEach(r -> rows.add(cells(r).stream().map(c -> {
                List<Node> content = inside(c);
                Node settings = c.child("w:tcPr");
                int span = 1;
                try {
                    span = settings == null || settings.val("w:gridSpan") == null ? 1 : Math.clamp(Integer.parseInt(settings.val("w:gridSpan")), 1, 50);
                } catch (NumberFormatException e) { /* as one */ }
                return new Cell(content, content.stream().map(this::read).toList(), span);
            }).toList()));
        }
        // A table that only holds the page together: its parts are paragraphs like any other.
        boolean frame = nested || rows.stream().mapToInt(List::size).sum() == 1 || rows.stream().flatMap(Collection::stream).anyMatch(c -> c.paragraphs().stream().filter(p -> !p.text().empty()).count() > 3
                || c.paragraphs().stream().anyMatch(p -> !p.boxes().isEmpty() || QUESTION_IN_CELL.matcher(p.text().text()).matches()));
        if (nested) {
            int r = 0;
            for (Node row : rows(t)) {
                r++;
                int c = 0;
                for (Node cell : cells(row)) {
                    String at = id + ".r" + r + ".c" + ++c + ".";
                    everything(cell, at);
                }
            }
        } else if (frame) {
            for (int r = 0; r < rows.size(); r++) {
                for (int c = 0; c < rows.get(r).size(); c++) {
                    String at = id + ".r" + (r + 1) + ".c" + (c + 1) + ".";
                    for (Paragraph p : rows.get(r).get(c).paragraphs()) {
                        if (!p.text().empty()) add(block(at + "p" + p.no(), p));
                        boxes(p, at);
                    }
                }
            }
        } else {
            StringBuilder text = new StringBuilder();
            List<Mark> marks = new ArrayList<>();
            Set<String> lost = new LinkedHashSet<>();
            boolean said = false;
            for (List<Cell> row : rows) {
                text.append(text.isEmpty() ? "|" : "\n|");
                for (Cell cell : row) {
                    text.append(' ');
                    int start = text.length();
                    for (Paragraph p : cell.paragraphs()) {
                        if (p.text().empty()) continue;
                        if (text.length() > start) text.append(' ');
                        int at = text.length();
                        text.append(p.text().text().replace('\n', ' ').replace('\t', ' '));
                        p.text().marks().forEach(m -> marks.add(new Mark(m.from() + at, m.to() + at, m.style())));
                        lost.addAll(p.lost());
                        said = true;
                    }
                    text.append(" |").append("  |".repeat(cell.span() - 1));
                }
            }
            if (said) add(new Block(id, first, null, null, lost.isEmpty() ? Kind.TABLE : Kind.UNREADABLE, text.toString(), List.copyOf(marks), lost.isEmpty() ? null : String.join(", ", lost)));
        }
    }

    private void everything(Node n, String at) {
        for (Node c : n.children) {
            if (c.name.equals("w:p")) paragraph(c, at);
            else if (c.name.equals("w:tbl")) table(c, at);
            else if (!SKIPPED.contains(c.name)) everything(c, at);
        }
    }

    private static List<Node> rows(Node t) { return through(t, "w:tr"); }

    private static List<Node> cells(Node row) { return through(row, "w:tc"); }

    private static List<Node> inside(Node cell) { return through(cell, "w:p"); }

    /** Those of this name, also inside the elements Word puts around them for content controls and changes. */
    private static List<Node> through(Node n, String name) {
        List<Node> found = new ArrayList<>();
        for (Node c : n.children) {
            if (c.name.equals(name)) found.add(c);
            else if (!SKIPPED.contains(c.name)) found.addAll(through(c, name));
        }
        return found;
    }

    // ---- text ----

    /** The pieces as one RICH text. What the tutor typed says the same as in Word: a star stays a star. */
    private static Text written(List<Piece> pieces) {
        StringBuilder raw = new StringBuilder(); // only what was typed, to find formulas that go over several runs
        for (Piece p : pieces) raw.append(p.rich() || p.look().raised() != 0 ? "\uFFFC".repeat(p.text().length()) : p.text());
        boolean[] formula = new boolean[raw.length()];
        for (Matcher m = TYPED_FORMULA.matcher(raw); m.find(); ) {
            if (Formulas.problem(m.group()) == null) Arrays.fill(formula, m.start(), m.end(), true);
        }
        StringBuilder out = new StringBuilder();
        List<Mark> marks = new ArrayList<>();
        Map<Style, Integer> open = new HashMap<>();
        int at = 0;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            Set<Style> styles = p.look().styles();
            for (Style s : Style.values()) {
                if (styles.contains(s)) open.putIfAbsent(s, out.length());
                else Optional.ofNullable(open.remove(s)).ifPresent(from -> marks.add(new Mark(from, out.length(), s)));
            }
            if (p.rich()) out.append(p.text());
            else if (p.look().raised() != 0 && !p.text().isBlank()) {
                StringBuilder small = new StringBuilder(p.text());
                while (i + 1 < pieces.size() && !pieces.get(i + 1).rich() && pieces.get(i + 1).look().equals(p.look())) { // one sign in several runs
                    at += pieces.get(i).text().length();
                    small.append(pieces.get(++i).text());
                }
                String said = small.toString().strip();
                out.append(p.look().raised() > 0 ? "$^{" : "$_{").append(said.matches("[A-Za-z0-9+\\-−,.()=*/]+") ? said : "\\text{" + said.replaceAll("([{}$%#&_])", "\\\\$1").replaceAll("\\\\(?![{}$%#&_])", "") + "}").append("}$");
            } else {
                for (int k = 0; k < p.text().length(); k++) {
                    if (formula[at + k]) out.append(p.text().charAt(k));
                    else out.append(RichText.escaped(p.text().charAt(k)));
                }
            }
            at += pieces.get(i).text().length();
        }
        open.forEach((s, from) -> marks.add(new Mark(from, out.length(), s)));
        return new Text(out.toString(), marks.stream().filter(m -> m.to() > m.from()).sorted(Comparator.comparingInt(Mark::from)).toList());
    }
}
