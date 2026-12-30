package com.project2.ism.Service.Invoice;

import com.project2.ism.Exception.InvoiceApiException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class InvoiceLogoTest {

    @Test
    void aBigPicture_isStoredAsASmallPng() throws IOException {
        for (String format : new String[]{"png", "jpeg"}) {
            String stored = InvoiceLogo.normalise(dataUrl(format, 1200, 300));
            assertTrue(stored.startsWith("data:image/png;base64,"), format);
            BufferedImage picture = read(stored);
            assertEquals(600, picture.getWidth());
            assertEquals(150, picture.getHeight());
        }
    }

    @Test
    void aSmallPicture_isNotEnlarged() throws IOException {
        assertEquals(100, read(InvoiceLogo.normalise(dataUrl("png", 100, 40))).getWidth());
    }

    @Test
    void anythingElse_isRefused() throws IOException {
        assertThrows(InvoiceApiException.class, () -> InvoiceLogo.normalise("data:image/png;base64,aGVsbG8="));
        assertThrows(InvoiceApiException.class, () -> InvoiceLogo.normalise("data:image/png;base64,***"));
        assertThrows(InvoiceApiException.class, () -> InvoiceLogo.normalise("data:image/svg+xml;base64,PHN2Zy8+"));
        String tooWide = dataUrl("png", 4001, 1);
        assertThrows(InvoiceApiException.class, () -> InvoiceLogo.normalise(tooWide));
        String tooHeavy = "data:image/png;base64," + "A".repeat(700_000);
        assertThrows(InvoiceApiException.class, () -> InvoiceLogo.normalise(tooHeavy));
    }

    private static BufferedImage read(String dataUrl) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1))));
    }

    private static String dataUrl(String format, int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, bytes);
        return "data:image/" + format + ";base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
}
