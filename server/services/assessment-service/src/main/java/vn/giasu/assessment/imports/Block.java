package vn.giasu.assessment.imports;

import java.util.List;
import java.util.UUID;

/**
 * One piece of an exam as it was read, in the order of the source. id: where it is in the source, the same each time the file is read.
 * no: of a Word file the number of its paragraph, counted from 1 with the empty ones, which is how the page finds it again. box: of a picture
 * or PDF the part of the page, x, y, width, height from 0 to 1. text: RICH, see RichText. note: why a part could not be read; the text then
 * has a word in square brackets where it was.
 */
public record Block(String id, int no, PageRef page, List<Double> box, Kind kind, String text, List<Mark> marks, String note) {
    public enum Kind { TEXT, TABLE, IMAGE, UNREADABLE }
    public enum Style { BOLD, ITALIC, UNDERLINE, COLOR, HIGHLIGHT }
    /** How the characters from `from` up to `to` looked. Kept apart from the text, because it often shows the right answer. */
    public record Mark(int from, int to, Style style) {}
    /** A page of a file of the tutor; it stays the same when the pages are put in another order. */
    public record PageRef(UUID fileId, int index) {}
    /** id: what the text calls it, `![](file:id)`, until it is stored. */
    public record Picture(UUID id, String mime, byte[] data) {}
    public record Read(List<Block> blocks, List<Picture> pictures) {}
}
