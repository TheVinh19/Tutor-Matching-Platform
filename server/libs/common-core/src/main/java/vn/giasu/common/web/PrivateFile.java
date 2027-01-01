package vn.giasu.common.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

/** A file one person sends for a few others to read (P14): checked when it comes in, never given a public address. */
public record PrivateFile(String name, String mime, byte[] data) {
    public static final int MAX_BYTES = 10 * 1024 * 1024;

    /** Refuses what is too large, or is not a PDF, JPG or PNG by both its name and its first bytes. */
    public static PrivateFile of(MultipartFile file) {
        String name = cleanName(file.getOriginalFilename());
        if (file.getSize() > MAX_BYTES) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE", "Mỗi tệp tối đa 10 MB");
        try {
            byte[] data = file.getBytes();
            FileKind kind = FileKind.of(name, data)
                    .orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "FILE_TYPE", "Chỉ nhận tệp PDF, JPG hoặc PNG đúng định dạng"));
            return new PrivateFile(name, kind.mime, data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Pictures show in the page; a PDF is always a download, so that nothing in it runs under our address. */
    public ResponseEntity<byte[]> response() {
        boolean picture = mime.startsWith("image/");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime)).cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, (picture ? ContentDisposition.inline() : ContentDisposition.attachment()).filename(name, StandardCharsets.UTF_8).build().toString())
                .body(data);
    }

    public static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Không tìm thấy tệp"); }

    public static ApiException purged() { return new ApiException(HttpStatus.GONE, "FILE_PURGED", "Tệp đã được xóa sau thời hạn lưu"); }

    /** The last part of a path, without control characters, at most 150 characters with its ending kept. */
    static String cleanName(String original) {
        String name = original == null ? "" : original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).replaceAll("\\p{C}", "").strip();
        if (name.length() > 150) name = name.substring(0, 140) + name.substring(name.length() - 10);
        return name.isEmpty() ? "tep" : name;
    }
}
