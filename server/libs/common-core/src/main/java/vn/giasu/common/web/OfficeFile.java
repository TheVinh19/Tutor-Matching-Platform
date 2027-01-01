package vn.giasu.common.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Word and PowerPoint files are ZIP archives: looked into, within limits, because any archive can be given their name. */
final class OfficeFile {
    private static final int MAX_ENTRIES = 2_000;
    private static final long MAX_UNPACKED = 100L * 1024 * 1024;

    private OfficeFile() {}

    /** Empty for anything that is not what its name says, holds macros, or unpacks to more than a real document would. */
    static Optional<String> mime(String name, byte[] data) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".docx")) return holds(data, "word/document.xml") ? Optional.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document") : Optional.empty();
        if (lower.endsWith(".pptx")) return holds(data, "ppt/presentation.xml") ? Optional.of("application/vnd.openxmlformats-officedocument.presentationml.presentation") : Optional.empty();
        return Optional.empty();
    }

    private static boolean holds(byte[] data, String main) {
        Set<String> names = new HashSet<>();
        byte[] buffer = new byte[8192];
        long unpacked = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                String entry = e.getName().toLowerCase(Locale.ROOT);
                if (names.size() >= MAX_ENTRIES || entry.endsWith("vbaproject.bin")) return false;
                names.add(entry);
                for (int n; (n = zip.read(buffer)) > 0; ) if ((unpacked += n) > MAX_UNPACKED) return false;
            }
        } catch (IOException | IllegalArgumentException broken) {
            return false;
        }
        return names.contains("[content_types].xml") && names.contains(main);
    }
}
