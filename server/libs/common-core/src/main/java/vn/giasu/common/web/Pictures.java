package vn.giasu.common.web;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Profile pictures people upload: checked, then drawn again, so that nothing but the picture is stored. */
public final class Pictures {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_SIDE = 4096;
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private Pictures() {}

    /** The picture as a new JPEG, without the EXIF data, which often holds the place where a phone took it. */
    public static byte[] jpegOf(byte[] upload) {
        if (upload.length > MAX_BYTES) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "PICTURE_TOO_LARGE", "Ảnh tối đa 2 MB");
        String format = startsWith(upload, JPEG) ? "jpeg" : startsWith(upload, PNG) ? "png" : null;
        if (format == null) throw unreadable();
        ImageReader reader = ImageIO.getImageReadersByFormatName(format).next();
        try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
            reader.setInput(in, true, true);
            // From the header, before any pixel is unpacked: a small file can claim a picture that fills the memory.
            if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
                throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "PICTURE_TOO_LARGE", "Ảnh tối đa " + MAX_SIDE + " pixel mỗi chiều");
            }
            BufferedImage source = reader.read(0);
            BufferedImage plain = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = plain.createGraphics();
            g.drawImage(source, 0, 0, Color.WHITE, null); // JPEG has no transparency
            g.dispose();
            var out = new ByteArrayOutputStream();
            ImageIO.write(plain, "jpeg", out);
            return out.toByteArray();
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException | NegativeArraySizeException e) {
            throw unreadable();
        } finally {
            reader.dispose();
        }
    }

    /** For whoever asked only; the address changes with the picture, so a short cache never shows an old one. */
    public static ResponseEntity<byte[]> forOwner(byte[] jpeg) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff").body(jpeg);
    }

    private static boolean startsWith(byte[] data, byte[] magic) {
        return data.length > magic.length && Arrays.equals(data, 0, magic.length, magic, 0, magic.length);
    }

    private static ApiException unreadable() {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PICTURE_TYPE", "Chỉ nhận ảnh JPG hoặc PNG đúng định dạng");
    }
}
