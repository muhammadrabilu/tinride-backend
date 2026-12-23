package com.tinride.photo;

import com.tinride.common.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded photo into a 512 × 512 JPEG. Redrawing the pixels into a new file drops everything else in the
 * original, location and camera data (EXIF) included, and keeps every photo small.
 */
@Component
public class PhotoProcessor {

    public static final int SIZE = 512;
    /** Full-size camera photos can be large; everything is shrunk to SIZE anyway. */
    public static final long MAX_BYTES = 10L * 1024 * 1024;

    public byte[] toProfileJpeg(byte[] upload) {
        if (upload == null || upload.length == 0) throw notAPhoto();
        if (upload.length > MAX_BYTES) throw tooLarge();
        // Judge by the content, not the file name or the type the phone claims
        if (!isJpeg(upload) && !isPng(upload)) throw notAPhoto();

        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(upload));
        } catch (IOException | RuntimeException e) {
            source = null;
        }
        if (source == null) throw notAPhoto();
        // Phone cameras often store a portrait photo as landscape pixels plus an EXIF "rotate me" tag. The tag is
        // dropped below with the rest of the EXIF, so turn the pixels upright first.
        if (isJpeg(upload)) source = upright(source, exifOrientation(upload));

        // Centre square, scaled to SIZE (smaller photos are scaled up so every avatar is the same size)
        int side = Math.min(source.getWidth(), source.getHeight());
        int x = (source.getWidth() - side) / 2;
        int y = (source.getHeight() - side) / 2;
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            // Transparent PNG areas become white rather than black
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, SIZE, SIZE);
            g.drawImage(source, 0, 0, SIZE, SIZE, x, y, x + side, y + side, null);
        } finally {
            g.dispose();
        }
        return jpeg(out);
    }

    /** Applies EXIF orientation 2–8 (1 and anything unknown: as is). */
    static BufferedImage upright(BufferedImage src, int orientation) {
        if (orientation < 2 || orientation > 8) return src;
        int w = src.getWidth(), h = src.getHeight();
        boolean swap = orientation >= 5;
        AffineTransform t = new AffineTransform();
        switch (orientation) {
            case 2 -> { t.translate(w, 0); t.scale(-1, 1); }
            case 3 -> { t.translate(w, h); t.rotate(Math.PI); }
            case 4 -> { t.translate(0, h); t.scale(1, -1); }
            case 5 -> { t.rotate(-Math.PI / 2); t.scale(-1, 1); }
            case 6 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
            case 7 -> { t.scale(-1, 1); t.translate(-h, 0); t.translate(0, w); t.rotate(3 * Math.PI / 2); }
            case 8 -> { t.translate(0, w); t.rotate(3 * Math.PI / 2); }
            default -> { }
        }
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /**
     * The EXIF orientation tag (0x0112) of a JPEG, or 1 when there is none or it can't be read. Walks the JPEG
     * segments to the APP1 "Exif" block, then IFD0 of its TIFF data.
     */
    static int exifOrientation(byte[] b) {
        try {
            int i = 2;
            while (i + 4 <= b.length && (b[i] & 0xFF) == 0xFF) {
                int marker = b[i + 1] & 0xFF;
                if (marker == 0xDA || marker == 0xD9) break; // image data starts: no EXIF before it
                int length = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
                int data = i + 4;
                if (marker == 0xE1 && length >= 8 && data + 6 <= b.length
                        && b[data] == 'E' && b[data + 1] == 'x' && b[data + 2] == 'i' && b[data + 3] == 'f'
                        && b[data + 4] == 0 && b[data + 5] == 0) {
                    int tiff = data + 6;
                    boolean little = b[tiff] == 'I' && b[tiff + 1] == 'I';
                    if (!little && !(b[tiff] == 'M' && b[tiff + 1] == 'M')) return 1;
                    int ifd = tiff + read32(b, tiff + 4, little);
                    int entries = read16(b, ifd, little);
                    for (int e = 0; e < entries; e++) {
                        int entry = ifd + 2 + e * 12;
                        if (read16(b, entry, little) == 0x0112) return read16(b, entry + 8, little);
                    }
                    return 1;
                }
                i += 2 + length;
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            // A broken EXIF block: treat as upright
        }
        return 1;
    }

    private static int read16(byte[] b, int at, boolean little) {
        return little ? (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 : (b[at] & 0xFF) << 8 | (b[at + 1] & 0xFF);
    }

    private static int read32(byte[] b, int at, boolean little) {
        return little
                ? (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24
                : (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | (b[at + 3] & 0xFF);
    }

    private static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static boolean isJpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] b) {
        return b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    static ApiException notAPhoto() {
        return new ApiException(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG photo.");
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "This photo is too large. Choose one under 10 MB.");
    }
}
