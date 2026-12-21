package pt.urbanfix.photos;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.PhotoContracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageValidationTest {
    private final ImageValidation validation = new ImageValidation();

    @Test
    void acceptsStandardTwelveMegapixelPhonePhotos() throws IOException {
        var photo = image(4032, 3024, BufferedImage.TYPE_INT_RGB, "jpeg");
        assertThat(photo.length).isLessThan(PhotoContracts.MAX_PHOTO_BYTES);
        var stored = validation.validate(photo);
        assertThat(ImageIO.read(new ByteArrayInputStream(stored.thumbnail())).getWidth()).isLessThanOrEqualTo(420);
        validation.validate(image(3024, 4032, BufferedImage.TYPE_INT_RGB, "jpeg"));
    }

    @Test
    void acceptsTheExactPixelLimitAndRejectsOneRowMore() throws IOException {
        assertThat(4096 * 4096).isEqualTo(ImageValidation.MAX_PIXELS);
        validation.validate(image(4096, 4096, BufferedImage.TYPE_INT_RGB, "jpeg"));
        rejected(image(4096, 4097, BufferedImage.TYPE_INT_RGB, "jpeg"), "up to 16 megapixels. This one is 4096 x 4097 pixels");
    }

    @Test
    void rejectsDecompressionBombsFromTheirHeader() {
        // Tiny files that claim huge rasters must fail before any pixels are decoded.
        rejected(pngHeader(50_000, 50_000, 8), "16 megapixels");
        rejected(pngHeader(Integer.MAX_VALUE, Integer.MAX_VALUE, 8), "16 megapixels");
        rejected(pngHeader(4096, 4096, 16), "too much colour data");
    }

    @Test
    void rejectsMalformedOversizedAndUnsupportedFiles() throws IOException {
        var valid = image(800, 400, BufferedImage.TYPE_INT_RGB, "png");
        rejected(Arrays.copyOf(valid, 60), "not a readable JPEG or PNG");
        rejected(new byte[] {1, 2, 3}, null);
        rejected(image(80, 40, BufferedImage.TYPE_INT_RGB, "gif"), null);
        rejected(new byte[PhotoContracts.MAX_PHOTO_BYTES + 1], null);
        rejected(new byte[0], null);
    }

    private void rejected(byte[] content, String message) {
        assertThatThrownBy(() -> validation.validate(content)).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
            assertThat(error.getStatusCode().value()).isEqualTo(400);
            if (message != null) assertThat(error.getReason()).contains(message);
        });
    }

    private static byte[] image(int width, int height, int type, String format) throws IOException {
        try (var output = new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(new BufferedImage(width, height, type), format, output)).isTrue();
            return output.toByteArray();
        }
    }

    private static byte[] pngHeader(int width, int height, int bits) {
        var chunk = ByteBuffer.allocate(17).put("IHDR".getBytes()).putInt(width).putInt(height)
                .put((byte) bits).put((byte) 6).put(new byte[3]).array();
        var crc = new CRC32();
        crc.update(chunk);
        return ByteBuffer.allocate(33).put(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10})
                .putInt(13).put(chunk).putInt((int) crc.getValue()).array();
    }
}
