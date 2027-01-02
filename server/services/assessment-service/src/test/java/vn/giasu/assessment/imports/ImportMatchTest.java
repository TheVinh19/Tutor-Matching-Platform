package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.giasu.assessment.imports.Block.Kind;
import vn.giasu.assessment.imports.Block.PageRef;
import vn.giasu.assessment.imports.Parsed.Question;

class ImportMatchTest {
    private static final UUID FILE = UUID.randomUUID();

    private static Block on(UUID file, int page, String id, double y, double h) { return new Block(id, 0, new PageRef(file, page), List.of(0.1, y, 0.8, h), Kind.TEXT, id, List.of(), null); }
    private static Block at(String id, double y) { return on(FILE, 0, id, y, 0.04); }
    private static Block word(String id) { return new Block(id, 1, null, null, Kind.TEXT, id, List.of(), null); }
    private static List<Question> questions(List<Block> blocks) { return blocks.stream().map(b -> question(b.id())).toList(); }
    private static Question question(String ref) { return new Question(ref, "", null, 1, null, "", List.of(), null, null, "", null, List.of(ref), List.of(), List.of()); }
    private static Map<String, String> match(List<Block> old, List<Block> now) { return ImportMatch.of(questions(old), ImportMatch.byId(old), questions(now), ImportMatch.byId(now)); }

    @Test
    void oneMoreQuestionAtTheTopMovesNoneOfTheOthers() {
        List<Block> old = List.of(at("b1", 0.2), at("b2", 0.3), at("b3", 0.4));
        List<Block> now = List.of(at("b1", 0.1), at("b2", 0.205), at("b3", 0.298), at("b4", 0.4));
        assertEquals(Map.of("b2", "b1", "b3", "b2", "b4", "b3"), match(old, now));
    }

    @Test
    void whatTouchesTwoIsLeftToTheTutor() {
        assertEquals(Map.of(), match(List.of(on(FILE, 0, "a", 0.2, 0.2)), List.of(at("b1", 0.22), at("b2", 0.3))), "two new in one old");
        assertEquals(Map.of(), match(List.of(at("a1", 0.22), at("a2", 0.3)), List.of(on(FILE, 0, "b", 0.2, 0.2))), "one new over two old");
    }

    @Test
    void thePlaceCountsAndNotTheOrder() {
        List<Block> old = List.of(on(FILE, 0, "a", 0.1, 0.04), on(FILE, 1, "b", 0.1, 0.04));
        assertEquals(Map.of("x", "b", "y", "a"), match(old, List.of(on(FILE, 1, "x", 0.11, 0.03), on(FILE, 0, "y", 0.1, 0.05))));
        assertEquals(Map.of(), match(old, List.of(on(UUID.randomUUID(), 0, "x", 0.1, 0.04))), "the same place in another file");
    }

    @Test
    void wordIsMatchedByItsParagraphs() {
        List<Block> blocks = Arrays.asList(word("p3"), word("p9"));
        assertEquals(Map.of("p3", "p3", "p9", "p9"), match(blocks, blocks));
        List<Question> two = List.of(question("p3"), question("p3~2"));
        assertEquals(Map.of("p3", "p3", "p3~2", "p3~2"), ImportMatch.of(two, ImportMatch.byId(blocks), two, ImportMatch.byId(blocks)), "two questions in one paragraph");
    }
}
