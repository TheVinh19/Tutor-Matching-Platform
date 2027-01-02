package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.giasu.assessment.imports.Block.Kind;
import vn.giasu.assessment.imports.Block.Read;
import vn.giasu.assessment.imports.Block.Style;
import vn.giasu.assessment.questions.RichText;
import vn.giasu.common.web.ApiException;

class DocxReaderTest {
    private static final String SPACES = "xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main' xmlns:m='http://schemas.openxmlformats.org/officeDocument/2006/math' "
            + "xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships' xmlns:a='http://schemas.openxmlformats.org/drawingml/2006/main' "
            + "xmlns:mc='http://schemas.openxmlformats.org/markup-compatibility/2006' xmlns:wps='http://schemas.microsoft.com/office/word/2010/wordprocessingShape' "
            + "xmlns:wp='http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing' xmlns:o='urn:schemas-microsoft-com:office:office' xmlns:c='http://schemas.openxmlformats.org/drawingml/2006/chart'";

    static byte[] sample(String name) {
        try (var in = DocxReaderTest.class.getResourceAsStream("/imports/" + name + ".docx")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] zip(Map<String, byte[]> parts) {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var p : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(p.getKey()));
                zip.write(p.getValue());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static byte[] xml(String root, String inside) { return ("<" + root + " " + SPACES + ">" + inside + "</" + root + ">").getBytes(StandardCharsets.UTF_8); }

    private static byte[] file(String body, Map<String, byte[]> more) {
        Map<String, byte[]> parts = new LinkedHashMap<>(more);
        parts.put("word/document.xml", xml("w:document", "<w:body>" + body + "</w:body>"));
        return zip(parts);
    }

    private static Read read(String body) { return DocxReader.read(file(body, Map.of())); }
    private static String p(String inside) { return "<w:p>" + inside + "</w:p>"; }
    private static String r(String text) { return "<w:r><w:t xml:space='preserve'>" + text + "</w:t></w:r>"; }
    private static String r(String look, String text) { return "<w:r><w:rPr>" + look + "</w:rPr><w:t xml:space='preserve'>" + text + "</w:t></w:r>"; }
    private static List<String> texts(Read read) { return read.blocks().stream().map(Block::text).toList(); }
    private static List<String> marked(Block b, Style style) { return b.marks().stream().filter(m -> m.style() == style).map(m -> b.text().substring(m.from(), m.to())).toList(); }

    private static byte[] png(int w, int h) {
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_BYTE_BINARY), "png", out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cong-thuc", "bang-va-anh", "dam-va-bang", "bon-muoi-cau", "ba-phan", "lech-so", "thieu-dap-an"})
    void everySampleCanBeDrawnAndReadsTheSameTwice(String name) {
        Read read = DocxReader.read(sample(name));
        assertEquals(read.blocks(), DocxReader.read(sample(name)).blocks());
        assertEquals(read.blocks().size(), read.blocks().stream().map(Block::id).distinct().count());
        for (Block b : read.blocks()) {
            assertNull(RichText.problem(b.text()), b.text());
            assertTrue(b.kind() != Kind.UNREADABLE, b.toString());
            b.marks().forEach(m -> assertTrue(m.from() >= 0 && m.to() <= b.text().length() && m.from() < m.to(), b.toString()));
        }
    }

    @Test
    void wordsOwnNumbersAndFormulas() {
        List<String> t = texts(DocxReader.read(sample("cong-thuc")));
        assertEquals("ĐỀ KIỂM TRA CÔNG THỨC", t.getFirst());
        assertEquals("Câu 1. Rút gọn $\\frac{{x}^{2}-1}{x+1}$ rồi chọn đáp án đúng.", t.get(1));
        assertEquals(List.of("A. một", "B. hai", "C. $\\frac{1}{2}$", "D. không có"), t.subList(2, 6));
        assertTrue(t.get(6).startsWith("Câu 2. Tính $"), t.get(6));
        assertEquals("A. một", t.get(7)); // letters begin again
        assertEquals(10, t.stream().filter(s -> s.matches("Câu \\d+\\. .*\\$.+\\$.*")).count());
    }

    @Test
    void tablesPicturesAndTabs() {
        Read read = DocxReader.read(sample("bang-va-anh"));
        Block table = read.blocks().stream().filter(b -> b.kind() == Kind.TABLE).findFirst().orElseThrow();
        assertEquals("| Bạn | Số sách |\n| An | 3 |\n| Bình | 5 |\n| Chi | 4 |\n| Dũng | 1 |", table.text());
        assertTrue(texts(read).contains("A. An\tB. Bình\tC. Chi\tD. Dũng"), texts(read).toString());
        assertEquals(1, read.pictures().size());
        assertEquals("image/png", read.pictures().getFirst().mime());
        Block picture = read.blocks().stream().filter(b -> b.text().contains("](file:" + read.pictures().getFirst().id() + ")")).findFirst().orElseThrow();
        assertEquals(Kind.IMAGE, picture.kind());
    }

    @Test
    void howTheTextLooked() {
        List<Block> bold = DocxReader.read(sample("dam-va-bang")).blocks().stream().filter(b -> b.marks().stream().anyMatch(m -> m.style() == Style.BOLD)).toList();
        assertEquals(List.of("B. 2", "A. 7", "D. 10", "BẢNG ĐÁP ÁN"), bold.stream().map(Block::text).toList());
        Block b = read(p(r("A. ") + r("<w:b/><w:color w:val='FF0000'/>", "đỏ ") + r("<w:b w:val='0'/><w:u w:val='single'/>", "gạch") + r("<w:highlight w:val='yellow'/>", " nền") + r("<w:color w:val='auto'/><w:u w:val='none'/>", " thường")))
                .blocks().getFirst();
        assertEquals(List.of("đỏ "), marked(b, Style.BOLD));
        assertEquals(List.of("đỏ "), marked(b, Style.COLOR));
        assertEquals(List.of("gạch"), marked(b, Style.UNDERLINE));
        assertEquals(List.of(" nền"), marked(b, Style.HIGHLIGHT));
    }

    @Test
    void looksComeFromStylesToo() {
        byte[] styles = xml("w:styles", "<w:style w:type='paragraph' w:styleId='Dung'><w:basedOn w:val='Goc'/></w:style><w:style w:type='paragraph' w:styleId='Goc'><w:rPr><w:b/></w:rPr></w:style>"
                + "<w:style w:type='character' w:styleId='Do'><w:rPr><w:color w:val='C00000'/></w:rPr></w:style><w:style w:type='paragraph' w:styleId='Vong'><w:basedOn w:val='Vong'/></w:style>");
        List<Block> blocks = DocxReader.read(file(p("<w:pPr><w:pStyle w:val='Dung'/></w:pPr>" + r("B. 2")) + p(r("<w:rStyle w:val='Do'/>", "C. 3")) + p("<w:pPr><w:pStyle w:val='Vong'/></w:pPr>" + r("D. 4")), Map.of("word/styles.xml", styles))).blocks();
        assertEquals(List.of("B. 2"), marked(blocks.get(0), Style.BOLD));
        assertEquals(List.of("C. 3"), marked(blocks.get(1), Style.COLOR));
        assertEquals("D. 4", blocks.get(2).text());
    }

    @Test
    void listsGoOnBeginAgainAndComeFromStyles() {
        byte[] numbering = xml("w:numbering", "<w:abstractNum w:abstractNumId='5'><w:lvl w:ilvl='0'><w:start w:val='1'/><w:numFmt w:val='decimal'/><w:lvlText w:val='Câu %1:'/></w:lvl>"
                + "<w:lvl w:ilvl='1'><w:start w:val='1'/><w:numFmt w:val='lowerLetter'/><w:lvlText w:val='%2)'/></w:lvl></w:abstractNum>"
                + "<w:num w:numId='1'><w:abstractNumId w:val='5'/></w:num><w:num w:numId='2'><w:abstractNumId w:val='5'/><w:lvlOverride w:ilvl='0'><w:startOverride w:val='1'/></w:lvlOverride></w:num>");
        byte[] styles = xml("w:styles", "<w:style w:type='paragraph' w:styleId='Cau'><w:pPr><w:numPr><w:numId w:val='1'/></w:numPr></w:pPr></w:style>");
        String one = "<w:pPr><w:numPr><w:ilvl w:val='0'/><w:numId w:val='1'/></w:numPr></w:pPr>", sub = one.replace("w:ilvl w:val='0'", "w:ilvl w:val='1'"), two = one.replace("w:numId w:val='1'", "w:numId w:val='2'");
        Read read = DocxReader.read(file(p(one + r("một")) + p(sub + r("ý")) + p(sub + r("ý")) + p("<w:pPr><w:pStyle w:val='Cau'/></w:pPr>" + r("hai")) + p(sub + r("ý")) + p(two + r("lại")) + p(two + r("nữa"))
                + p("<w:pPr><w:pStyle w:val='Cau'/><w:numPr><w:numId w:val='0'/></w:numPr></w:pPr>" + r("không số")), Map.of("word/numbering.xml", numbering, "word/styles.xml", styles)));
        assertEquals(List.of("Câu 1: một", "a) ý", "b) ý", "Câu 2: hai", "a) ý", "Câu 1: lại", "Câu 2: nữa", "không số"), texts(read));
    }

    @Test
    void signsOfTheFormatStayWhatTheyAre() {
        assertEquals(List.of("2 \\* 3 \\_\\_\\_ 5\\$ và 10\\$"), texts(read(p(r("2 * 3 ___ 5$ và 10$")))));
        assertEquals(List.of("Giải $x^2=4$ và $\\frac{1}{2}$"), texts(read(p(r("Giải $x^") + r("2=4$ và $\\frac{1}{2}$")))));
        assertEquals(List.of("x$^{2}$ + H$_{2}$O, 10$^{-3}$ m"), texts(read(p(r("x") + r("<w:vertAlign w:val='superscript'/>", "2") + r(" + H") + r("<w:vertAlign w:val='subscript'/>", "2") + r("O, 10")
                + r("<w:vertAlign w:val='superscript'/>", "-") + r("<w:vertAlign w:val='superscript'/>", "3") + r(" m")))));
        assertEquals(List.of("α ≤ 5"), texts(read(p("<w:r><w:sym w:font='Symbol' w:char='F061'/></w:r>" + r(" ") + "<w:r><w:sym w:font='Symbol' w:char='F0A3'/></w:r>" + r(" 5")))));
    }

    @Test
    void changesCountAsAcceptedAndHiddenPartsAreNotLost() {
        assertEquals(List.of("giữ thêm trong link"), texts(read(p(r("giữ ") + "<w:del><w:r><w:delText>bỏ</w:delText></w:r></w:del><w:ins>" + r("thêm ") + "</w:ins><w:hyperlink>" + r("trong link") + "</w:hyperlink>"))));
        assertEquals(List.of("trong khung"), texts(read("<w:sdt><w:sdtPr/><w:sdtContent>" + p(r("trong khung")) + "</w:sdtContent></w:sdt>")));
        String box = "<w:drawing><wps:wsp><wps:txbx><w:txbxContent>" + p(r("A. trong hộp")) + "</w:txbxContent></wps:txbx></wps:wsp></w:drawing>";
        Read boxed = read(p(r("Câu 1.") + "<w:r><mc:AlternateContent><mc:Choice Requires='wps'>" + box + "</mc:Choice><mc:Fallback><w:pict>" + box + "</w:pict></mc:Fallback></mc:AlternateContent></w:r>"));
        assertEquals(List.of("Câu 1.", "A. trong hộp"), texts(boxed));
        assertEquals("p1.b1.p2", boxed.blocks().getLast().id());
    }

    @Test
    void aTableThatOnlyHoldsThePageTogetherIsText() {
        String cell = "<w:tc>%s</w:tc>";
        assertEquals(List.of("Câu 1. Một?", "A. 1", "Câu 2. Hai?", "A. 2"), texts(read("<w:tbl><w:tr>" + cell.formatted(p(r("Câu 1. Một?")) + p(r("A. 1"))) + cell.formatted(p(r("Câu 2. Hai?")) + p(r("A. 2"))) + "</w:tr></w:tbl>")));
        assertEquals(List.of("| Câu | 1 | 2 |\n| Đáp án | A | B |"), texts(read("<w:tbl><w:tr>" + cell.formatted(p(r("Câu"))) + cell.formatted(p(r("1"))) + cell.formatted(p(r("2"))) + "</w:tr><w:tr>"
                + cell.formatted(p(r("Đáp án"))) + cell.formatted(p(r("A"))) + cell.formatted(p(r("B"))) + "</w:tr></w:tbl>")));
        assertEquals(List.of("| a \\| b |  |\n| 1 | 2 |"), texts(read("<w:tbl><w:tr><w:tc><w:tcPr><w:gridSpan w:val='2'/></w:tcPr>" + p(r("a | b")) + "</w:tc></w:tr><w:tr>" + cell.formatted(p(r("1"))) + cell.formatted(p(r("2")))
                + "</w:tr></w:tbl>")));
    }

    @Test
    void whatCannotBeReadIsSaid() {
        Block mathType = read(p(r("Tính ") + "<w:object><o:OLEObject ProgID='Equation.DSMT4'/></w:object>" + r(" nhé"))).blocks().getFirst();
        assertEquals(Kind.UNREADABLE, mathType.kind());
        assertEquals("Tính [công thức] nhé", mathType.text());
        assertTrue(mathType.note().contains("MathType"), mathType.note());
        assertEquals(Kind.UNREADABLE, read(p("<m:oMath><m:unheardOf/></m:oMath>")).blocks().getFirst().kind());
        assertEquals("biểu đồ của Word", read(p("<w:r><w:drawing><c:chart/></w:drawing></w:r>")).blocks().getFirst().note());
        String image = p("<w:r><w:drawing><wp:docPr descr='Hình [1]'/><a:blip r:embed='r1'/></w:drawing></w:r>");
        byte[] links = "<Relationships><Relationship Id='r1' Target='media/a.%s'/></Relationships>".formatted("emf").getBytes(StandardCharsets.UTF_8);
        assertEquals("ảnh EMF", DocxReader.read(file(image, Map.of("word/_rels/document.xml.rels", links, "word/media/a.emf", new byte[40]))).blocks().getFirst().note());
        byte[] outside = "<Relationships><Relationship Id='r1' Target='http://x.test/a.png' TargetMode='External'/></Relationships>".getBytes(StandardCharsets.UTF_8);
        assertEquals("ảnh không nằm trong tệp", DocxReader.read(file(image, Map.of("word/_rels/document.xml.rels", outside))).blocks().getFirst().note());
    }

    @Test
    void picturesKeepTheirName() {
        byte[] links = "<Relationships><Relationship Id='r1' Target='media/a.png'/></Relationships>".getBytes(StandardCharsets.UTF_8);
        Read read = DocxReader.read(file(p("<w:r><w:drawing><wp:docPr descr='Hình [1]'/><a:blip r:embed='r1'/></w:drawing></w:r>").repeat(2), Map.of("word/_rels/document.xml.rels", links, "word/media/a.png", png(20, 10))));
        assertEquals(1, read.pictures().size());
        assertEquals("![Hình \\[1\\]](file:" + read.pictures().getFirst().id() + ")", read.blocks().getFirst().text());
        assertEquals(List.of(read.pictures().getFirst().id()), List.copyOf(RichText.files(read.blocks().getFirst().text())));
    }

    /** A label of Word that repeats its number thousands of times, before thousands of paragraphs. */
    @Test
    void aLabelCannotBlowUpTheText() {
        byte[] numbering = xml("w:numbering", "<w:abstractNum w:abstractNumId='5'><w:lvl w:ilvl='0'><w:start w:val='2000000000'/><w:numFmt w:val='decimal'/><w:lvlText w:val='" + "%1".repeat(20_000) + "'/></w:lvl></w:abstractNum>"
                + "<w:num w:numId='1'><w:abstractNumId w:val='5'/></w:num>");
        String one = p("<w:pPr><w:numPr><w:ilvl w:val='0'/><w:numId w:val='1'/></w:numPr></w:pPr>" + r("một"));
        Read read = DocxReader.read(file(one.repeat(50), Map.of("word/numbering.xml", numbering)));
        assertTrue(texts(read).stream().allMatch(t -> t.length() < 300), () -> "" + texts(read).getFirst().length());
        refused(file(p(r("a".repeat(1_000))).repeat(2_100), Map.of()));
    }

    private static void refused(byte[] docx) {
        ApiException e = assertThrows(ApiException.class, () -> DocxReader.read(docx));
        assertEquals(422, e.status().value());
        assertEquals("DOCX_BROKEN", e.code());
        assertNotNull(e.getMessage());
    }

    @Test
    void filesMadeToHarmAreRefused() {
        refused(new byte[] {1, 2, 3});
        refused(zip(Map.of("word/other.xml", new byte[3])));
        refused(zip(Map.of("word/document.xml", "<w:document".getBytes(StandardCharsets.UTF_8))));
        refused(zip(Map.of("word/document.xml", "<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///c:/windows/win.ini'>]><x>&e;</x>".getBytes(StandardCharsets.UTF_8))));
        refused(zip(Map.of("word/document.xml", "<!DOCTYPE x [<!ENTITY a 'aaaa'><!ENTITY b '&a;&a;&a;'>]><x>&b;</x>".getBytes(StandardCharsets.UTF_8))));
        refused(zip(Map.of("word/document.xml", new byte[21 * 1024 * 1024])));
        refused(file(p("<w:smartTag>".repeat(300) + "</w:smartTag>".repeat(300)), Map.of()));
        byte[] links = "<Relationships><Relationship Id='r1' Target='media/a.png'/></Relationships>".getBytes(StandardCharsets.UTF_8);
        refused(file(p("<w:r><w:drawing><a:blip r:embed='r1'/></w:drawing></w:r>"), Map.of("word/_rels/document.xml.rels", links, "word/media/a.png", png(6000, 5000))));
    }
}
