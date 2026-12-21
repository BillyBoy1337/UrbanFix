package pt.urbanfix.photos;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.PhotoContracts;

@Component
class ImageValidation {
    /** Covers 12 MP (4032 x 3024) and 16 MP (4624 x 3468) phone cameras. */
    static final int MAX_PIXELS = 16_777_216;
    /** A compressed 5 MB file can expand far beyond its size, so the decoded raster is bounded separately. */
    static final long MAX_DECODED_BYTES = 64L * 1024 * 1024;
    private static final int THUMBNAIL_EDGE = 420;

    // One decoded raster can use 64 MiB of the service's 384 MiB heap. Decode uploads one at a time.
    private final Semaphore decoder = new Semaphore(1, true);

    ValidatedImage validate(byte[] content) {
        if (content == null || content.length == 0 || content.length > PhotoContracts.MAX_PHOTO_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each photo must be between 1 byte and 5 MB.");
        }

        try {
            if (!decoder.tryAcquire(8, TimeUnit.SECONDS)) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Photo processing is busy. Retry this upload shortly.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Photo processing was interrupted.");
        }
        try {
            return decode(content);
        } finally {
            decoder.release();
        }
    }

    private static ValidatedImage decode(byte[] content) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalid();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) {
                    throw invalid();
                }
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Use an image of up to 16 megapixels. This one is %d x %d pixels.".formatted(width, height));
                }
                var rawType = reader.getRawImageType(0);
                int bitsPerPixel = rawType == null ? 32 : rawType.getColorModel().getPixelSize();
                if ((long) width * height * bitsPerPixel / 8 > MAX_DECODED_BYTES) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "This image uses too much colour data. Save it as a standard JPEG and try again.");
                }
                var image = reader.read(0);
                if (image == null) {
                    throw invalid();
                }
                var thumb = thumbnail(image);
                return new ValidatedImage("image/" + format, encode(image, format), encode(thumb, "png"));
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException unreadable) {
            throw invalid();
        }
    }

    private static BufferedImage thumbnail(BufferedImage image) {
        double scale = Math.min(1, (double) THUMBNAIL_EDGE / Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var thumbnail = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = thumbnail.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return thumbnail;
    }

    private static byte[] encode(BufferedImage image, String type) throws IOException {
        var output = new ByteArrayOutputStream();
        if (type.equals("jpeg") && image.getColorModel().hasAlpha()) {
            var opaque = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            var graphics = opaque.createGraphics();
            try {
                graphics.drawImage(image, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            image = opaque;
        }
        if (!ImageIO.write(image, type, output)) {
            throw new IOException("No writer for image format");
        }
        return output.toByteArray();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "This file is not a readable JPEG or PNG image.");
    }

    record ValidatedImage(String mediaType, byte[] content, byte[] thumbnail) {}
}
