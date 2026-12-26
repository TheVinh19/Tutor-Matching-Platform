package vn.giasu.care.tickets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FilesTest {
    private static final byte[] PDF = "%PDF-1.7 x".getBytes(StandardCharsets.US_ASCII);

    @Test
    void kindNeedsBothTheBytesAndTheName() {
        assertEquals(Optional.of(FileKind.PDF), FileKind.of("Bien lai.PDF", PDF));
        assertEquals(Optional.of(FileKind.JPEG), FileKind.of("a.jpeg", new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0 }));
        assertTrue(FileKind.of("virus.pdf", "MZ program".getBytes(StandardCharsets.US_ASCII)).isEmpty());
        assertTrue(FileKind.of("page.html", PDF).isEmpty());
        assertTrue(FileKind.of("a.png", PDF).isEmpty());
        assertTrue(FileKind.of("a.pdf", new byte[0]).isEmpty());
    }

    @Test
    void nameIsOnlyTheLastPartOfAPath() {
        assertEquals("a.pdf", Files.cleanName("C:\\tmp\\..\\a.pdf"));
        assertEquals("a.pdf", Files.cleanName("../../a.pdf"));
        assertEquals("ab.pdf", Files.cleanName("a\r\nb.pdf"));
        assertEquals("tep", Files.cleanName(null));
        assertTrue(Files.cleanName("x".repeat(400) + ".pdf").endsWith(".pdf"));
        assertEquals(150, Files.cleanName("x".repeat(400) + ".pdf").length());
    }
}
