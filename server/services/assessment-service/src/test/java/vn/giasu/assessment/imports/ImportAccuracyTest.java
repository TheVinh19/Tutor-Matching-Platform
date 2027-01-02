package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the Word files of the standard set and compares them with what a person wrote down for them in imports/expected. web/tests/e2e/exam-import.spec.ts does the same
 * with PDF files, scans and photos in a browser.
 */
class ImportAccuracyTest {
    private record Expected(String about, List<Question> questions) {}
    /** tables: as Markdown. pictures: how many. */
    private record Question(int no, String content, List<String> options, String correct, List<String> tables, Integer pictures) {}

    private static final Pattern FORMULA = Pattern.compile("\\$([^$]+)\\$"), TABLE = Pattern.compile("(?m)^\\|.*\\|$"), PICTURE = Pattern.compile("!\\[[^]]*]\\(file:[^)]*\\)");

    @ParameterizedTest
    @ValueSource(strings = {"bon-muoi-cau", "ba-phan", "bang-va-anh", "cong-thuc"})
    void everythingInTheWordFilesIsFound(String name) throws Exception {
        long start = System.nanoTime();
        Parsed read = ExamSplitter.split(DocxReader.read(DocxReaderTest.sample(name)).blocks());
        long ms = (System.nanoTime() - start) / 1_000_000;
        List<Question> wanted;
        try (var in = ImportAccuracyTest.class.getResourceAsStream("/imports/expected/" + name + ".json")) {
            wanted = JsonMapper.builder().build().readValue(in, Expected.class).questions();
        }
        int questions = 0, answers = 0, unmarked = 0, formulas = 0, allFormulas = 0, tables = 0, allTables = 0, pictures = 0, allPictures = 0;
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < wanted.size(); i++) {
            Question w = wanted.get(i);
            Parsed.Question q = i < read.questions().size() ? read.questions().get(i) : null;
            List<String> wantedFormulas = formulas(w.content(), w.options()), wantedTables = w.tables() == null ? List.of() : w.tables();
            int wantedPictures = w.pictures() == null ? 0 : w.pictures();
            allFormulas += wantedFormulas.size();
            allTables += wantedTables.size();
            allPictures += wantedPictures;
            if (q == null) { wrong.add(w.content()); continue; }
            if (q.no() == w.no() && words(q.content()).equals(words(w.content())) && q.options().stream().map(ImportAccuracyTest::words).toList().equals(w.options().stream().map(ImportAccuracyTest::words).toList())) questions++;
            else wrong.add(q.no() + " " + q.content() + " " + q.options());
            if (Objects.equals(q.correct(), w.correct())) answers++;
            else if (q.correct() != null && q.problems().isEmpty()) unmarked++;
            List<String> found = formulas(q.content(), q.options());
            for (String f : wantedFormulas) if (found.remove(f)) formulas++; else wrong.add(f + " not in " + found);
            for (String t : wantedTables) if (q.content().contains(t)) tables++;
            pictures += Math.min(wantedPictures, (int) PICTURE.matcher(q.content()).results().count());
        }
        System.out.printf("IMPORT %s.docx: questions %d/%d, answers %d/%d, wrong answers not marked %d, formulas %d/%d, tables %d/%d, pictures %d/%d, %d ms%n", name, questions, wanted.size(), answers,
                wanted.size(), unmarked, formulas, allFormulas, tables, allTables, pictures, allPictures, ms);
        assertEquals(0, unmarked);
        assertEquals(List.of(), wrong);
        assertEquals(List.of(wanted.size(), wanted.size(), wanted.size(), allTables, allPictures), List.of(read.questions().size(), questions, answers, tables, pictures));
    }

    private static List<String> formulas(String content, List<String> options) {
        return new ArrayList<>(Stream.concat(Stream.of(content), options.stream()).flatMap(t -> FORMULA.matcher(t).results().map(m -> plain(m.group(1)))).toList());
    }

    /** Braces and blanks say nothing about how a formula looks where there is one sign in them. */
    private static String plain(String latex) { return latex.replaceAll("\\{([^{}])}", "$1").replaceAll("\\s", ""); }

    /** Text without what is counted apart. */
    private static String words(String text) {
        return PICTURE.matcher(TABLE.matcher(FORMULA.matcher(text).replaceAll("\\$")).replaceAll("")).replaceAll("").replaceAll("\\s+", " ").strip();
    }
}
