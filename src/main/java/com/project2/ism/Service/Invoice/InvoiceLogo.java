package com.project2.ism.Service.Invoice;

import com.project2.ism.Exception.InvoiceApiException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Iterator;

/**
 * The company logo as printed on invoices. Whatever is uploaded is decoded and written again as a small PNG, so only
 * real pictures are kept and every PDF can draw them.
 */
final class InvoiceLogo {

    private static final int MAX_BYTES = 500 * 1024;
    private static final int MAX_SIDE = 4000;
    private static final int FIT_WIDTH = 600;
    private static final int FIT_HEIGHT = 240;
    private static final String PNG = "data:image/png;base64,";
    private static final String JPG = "data:image/jpeg;base64,";

    private InvoiceLogo() {
    }

    /** Takes a PNG or JPG data URL and returns the PNG data URL to store. */
    static String normalise(String dataUrl) {
        boolean png = dataUrl.startsWith(PNG);
        if (!png && !dataUrl.startsWith(JPG)) {
            throw bad("The logo must be a PNG or JPG picture.");
        }
        String encoded = dataUrl.substring(png ? PNG.length() : JPG.length());
        if (encoded.length() > MAX_BYTES * 4 / 3 + 4) {
            throw bad("The logo can be at most 500 KB.");
        }
        try {
            BufferedImage source = read(Base64.getDecoder().decode(encoded));
            double scale = Math.min(1.0, Math.min((double) FIT_WIDTH / source.getWidth(),
                    (double) FIT_HEIGHT / source.getHeight()));
            int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
            BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, null);
            g.dispose();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            return PNG + Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (IOException | IllegalArgumentException e) {
            throw bad("The logo could not be read. Save it again as a PNG or JPG and retry.");
        }
    }

    /** The size is checked before the picture is decoded: a tiny file can claim an enormous picture. */
    private static BufferedImage read(byte[] bytes) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("not a picture");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
                    throw bad("The logo picture is too large: at most 4000 x 4000 pixels.");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static InvoiceApiException bad(String message) {
        return InvoiceApiException.badRequest(message);
    }
}
