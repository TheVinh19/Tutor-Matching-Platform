package vn.giasu.common.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

class PrivateFileTest {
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

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static MultipartFile file(String name, byte[] data) { return new MockMultipartFile("file", name, null, data); }

    private static void refused(String name, byte[] data) {
        assertEquals("FILE_TYPE", assertThrows(ApiException.class, () -> PrivateFile.document(file(name, data))).code());
    }

    @Test
    void wordAndPowerPointOnlyAsDocuments() throws IOException {
        byte[] x = "<x/>".getBytes(StandardCharsets.US_ASCII);
        byte[] docx = zip(Map.of("[Content_Types].xml", x, "word/document.xml", x));
        assertTrue(PrivateFile.document(file("Bai.DOCX", docx)).mime().endsWith("wordprocessingml.document"));
        assertTrue(PrivateFile.document(file("a.pptx", zip(Map.of("[Content_Types].xml", x, "ppt/presentation.xml", x)))).mime().endsWith("presentationml.presentation"));
        assertEquals("application/pdf", PrivateFile.document(file("a.pdf", PDF)).mime());
        assertThrows(ApiException.class, () -> PrivateFile.of(file("a.docx", docx)));
        refused("a.pptx", docx);
        refused("a.docx", zip(Map.of("a.txt", x)));
        refused("a.docx", zip(Map.of("[Content_Types].xml", x, "word/document.xml", x, "word/vbaProject.bin", x)));
        refused("a.docx", zip(Map.of("[Content_Types].xml", x, "word/document.xml", x, "word/big.xml", new byte[200 * 1024 * 1024])));
        refused("a.docx", new byte[] {'P', 'K', 3, 4, 9, 9, 9});
    }

    @Test
    void nameIsOnlyTheLastPartOfAPath() {
        assertEquals("a.pdf", PrivateFile.cleanName("C:\\tmp\\..\\a.pdf"));
        assertEquals("a.pdf", PrivateFile.cleanName("../../a.pdf"));
        assertEquals("ab.pdf", PrivateFile.cleanName("a\r\nb.pdf"));
        assertEquals("tep", PrivateFile.cleanName(null));
        assertTrue(PrivateFile.cleanName("x".repeat(400) + ".pdf").endsWith(".pdf"));
        assertEquals(150, PrivateFile.cleanName("x".repeat(400) + ".pdf").length());
    }
}
