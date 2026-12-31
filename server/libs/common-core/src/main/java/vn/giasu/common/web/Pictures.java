package vn.giasu.common.web;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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

    /** The picture as a new JPEG, without the EXIF data, which often holds the place where a phone took it;
     * the way the phone was held is in there too, so the picture is turned upright first. */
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
            int turn = format.equals("jpeg") ? orientation(upload) : 1;
            int w = source.getWidth(), h = source.getHeight();
            BufferedImage plain = turn < 5 ? new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB) : new BufferedImage(h, w, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = plain.createGraphics();
            g.setColor(Color.WHITE); // JPEG has no transparency
            g.fillRect(0, 0, plain.getWidth(), plain.getHeight());
            g.drawImage(source, upright(turn, w, h), null);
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

    /** EXIF tag 0x0112, 1 to 8: how the camera was held. 1, upright, when there is none or it cannot be read. */
    private static int orientation(byte[] jpeg) {
        ByteBuffer b = ByteBuffer.wrap(jpeg);
        try {
            int at = 2;
            // The segments before the picture itself (FFDA); an APP1 (FFE1) can also hold something other than EXIF.
            while (b.getShort(at) != (short) 0xFFE1 || b.getInt(at + 4) != 0x45786966) {
                if (b.get(at) != (byte) 0xFF || b.getShort(at) == (short) 0xFFDA) return 1;
                at += 2 + (b.getShort(at + 2) & 0xFFFF);
            }
            int tiff = at + 10;
            b.order(b.getShort(tiff) == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
            int entry = tiff + b.getInt(tiff + 4) + 2;
            for (int left = b.getShort(entry - 2); left > 0; left--, entry += 12) {
                if (b.getShort(entry) == 0x0112) {
                    int turn = b.getShort(entry + 8);
                    return turn >= 1 && turn <= 8 ? turn : 1;
                }
            }
        } catch (IndexOutOfBoundsException e) {
            // Cut short or made up: the picture is taken as it is.
        }
        return 1;
    }

    private static AffineTransform upright(int orientation, int w, int h) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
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
