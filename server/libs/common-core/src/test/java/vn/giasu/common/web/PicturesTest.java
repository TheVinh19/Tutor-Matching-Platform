package vn.giasu.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PicturesTest {
    private static byte[] picture(String format, int type) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, type), format, out);
        return out.toByteArray();
    }

    @Test
    void dropsExifAndKeepsTheSize() throws Exception {
        byte[] jpeg = picture("jpeg", BufferedImage.TYPE_INT_RGB);
        byte[] exif = "Exif\0\0GPS 21.0285,105.8542".getBytes(StandardCharsets.ISO_8859_1);
        byte[] tagged = ByteBuffer.allocate(jpeg.length + exif.length + 4)
                .put(jpeg, 0, 2).put((byte) 0xFF).put((byte) 0xE1).putShort((short) (exif.length + 2)).put(exif).put(jpeg, 2, jpeg.length - 2).array();
        byte[] clean = Pictures.jpegOf(tagged);
        assertThat(new String(clean, StandardCharsets.ISO_8859_1)).doesNotContain("Exif").doesNotContain("GPS");
        BufferedImage read = ImageIO.read(new ByteArrayInputStream(clean));
        assertThat(new int[] {read.getWidth(), read.getHeight()}).containsExactly(40, 30);
    }

    @Test
    void transparentPngBecomesWhiteJpeg() throws Exception {
        byte[] clean = Pictures.jpegOf(picture("png", BufferedImage.TYPE_INT_ARGB));
        assertThat(clean).startsWith(0xFF, 0xD8, 0xFF);
        assertThat(ImageIO.read(new ByteArrayInputStream(clean)).getRGB(5, 5) & 0xFFFFFF).isEqualTo(0xFFFFFF);
    }

    @Test
    void refusesWhatIsNotAPicture() throws Exception {
        byte[] png = picture("png", BufferedImage.TYPE_INT_RGB);
        for (byte[] bad : new byte[][] {{}, "<html><script>alert(1)</script></html>".getBytes(), Arrays.copyOf(png, 8), Arrays.copyOf(png, 40)}) {
            assertThatThrownBy(() -> Pictures.jpegOf(bad)).isInstanceOf(ApiException.class).extracting("code").isEqualTo("PICTURE_TYPE");
        }
    }

    @Test
    void refusesTooManyBytesOrPixels() throws Exception {
        assertThatThrownBy(() -> Pictures.jpegOf(new byte[Pictures.MAX_BYTES + 1])).extracting("code").isEqualTo("PICTURE_TOO_LARGE");
        // A tiny file whose header claims 50000 x 50000 pixels.
        byte[] png = picture("png", BufferedImage.TYPE_INT_RGB);
        ByteBuffer.wrap(png).putInt(16, 50_000).putInt(20, 50_000);
        CRC32 crc = new CRC32();
        crc.update(png, 12, 17);
        ByteBuffer.wrap(png).putInt(29, (int) crc.getValue());
        assertThatThrownBy(() -> Pictures.jpegOf(png)).extracting("code").isEqualTo("PICTURE_TOO_LARGE");
    }
}
