package vn.giasu.care.tickets;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The kinds of file support accepts (P14), told by the first bytes and the name together, never by what the browser says. */
enum FileKind {
    PDF("application/pdf", List.of(".pdf"), 0x25, 0x50, 0x44, 0x46, 0x2D),
    JPEG("image/jpeg", List.of(".jpg", ".jpeg"), 0xFF, 0xD8, 0xFF),
    PNG("image/png", List.of(".png"), 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);

    final String mime;
    private final List<String> endings;
    private final int[] start;

    FileKind(String mime, List<String> endings, int... start) {
        this.mime = mime;
        this.endings = endings;
        this.start = start;
    }

    static Optional<FileKind> of(String name, byte[] data) {
        String lower = name.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(k -> k.endings.stream().anyMatch(lower::endsWith) && k.starts(data)).findFirst();
    }

    private boolean starts(byte[] data) {
        if (data.length < start.length) return false;
        for (int i = 0; i < start.length; i++) if ((data[i] & 0xFF) != start[i]) return false;
        return true;
    }
}
