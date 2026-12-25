package com.tinride.commission;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;

/** A receipt as a one-page A5 PDF the driver can keep or share, and Tin HQ can print. */
@Component
public class ReceiptPdf {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMMM yyyy, h:mm a", Locale.ENGLISH);
    // The theme's colours (Colors.kt): Ink, Muted, Yellow, Line
    private static final float[] INK = rgb(0x111111);
    private static final float[] MUTED = rgb(0x6B6A68);
    private static final float[] YELLOW = rgb(0xFFC400);
    private static final float[] LINE = rgb(0xE7E5DE);

    private static float[] rgb(int hex) {
        return new float[]{(hex >> 16 & 0xFF) / 255f, (hex >> 8 & 0xFF) / 255f, (hex & 0xFF) / 255f};
    }

    private final CommissionProperties properties;

    public ReceiptPdf(CommissionProperties properties) {
        this.properties = properties;
    }

    public byte[] render(PaymentReceipt r) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont regular = font(doc, "/fonts/PlusJakartaSans-Regular.ttf");
            PDFont bold = font(doc, "/fonts/PlusJakartaSans-Bold.ttf");
            PDPage page = new PDPage(PDRectangle.A5);
            doc.addPage(page);
            float w = page.getMediaBox().getWidth();
            float h = page.getMediaBox().getHeight();
            boolean reversal = r.getMethod() == PaymentMethod.REVERSAL;
            try (PDPageContentStream c = new PDPageContentStream(doc, page)) {
                // Ink header with the yellow bar
                fill(c, INK);
                c.addRect(0, h - 96, w, 96);
                c.fill();
                fill(c, YELLOW);
                c.addRect(0, h - 100, w, 4);
                c.fill();
                text(c, bold, 20, YELLOW, 32, h - 44, "Tin Ride");
                text(c, regular, 10, new float[]{1, 1, 1}, 32, h - 64, reversal ? "Commission payment reversal" : "Commission payment receipt");
                text(c, bold, 10, new float[]{1, 1, 1}, 32, h - 80, r.label());

                float y = h - 136;
                text(c, regular, 9, MUTED, 32, y, reversal ? "AMOUNT REVERSED" : "AMOUNT RECEIVED");
                text(c, bold, 26, INK, 32, y - 30, money(bold, Math.abs(r.getAmount())));
                y -= 66;

                List<String[]> rows = new ArrayList<>();
                rows.add(new String[]{"Driver", r.getDriverName() == null ? "" : r.getDriverName()});
                rows.add(new String[]{"Phone", r.getDriverPhone() == null ? "" : r.getDriverPhone()});
                if (r.getDriverIdNumber() != null) rows.add(new String[]{"Driver ID", r.getDriverIdNumber()});
                rows.add(new String[]{"Method", r.getMethod().label()});
                rows.add(new String[]{"Date", WHEN.format(r.getIssuedAt().atZone(LAGOS))});
                rows.add(new String[]{"Owed before", money(regular, r.getOwedBefore())});
                rows.add(new String[]{"Owed after", money(regular, r.getOwedAfter())});
                if (r.getReverses() != null) rows.add(new String[]{"Reverses", PaymentReceipt.label(r.getReverses())});
                rows.add(new String[]{"Approved by", r.getApprovedBy() == null ? "Tin HQ" : r.getApprovedBy()});
                if (r.getNote() != null) rows.add(new String[]{"Note", r.getNote()});
                for (String[] row : rows) {
                    text(c, regular, 10, MUTED, 32, y, row[0]);
                    text(c, regular, 10, INK, 130, y, fit(regular, 10, row[1], w - 162));
                    stroke(c, LINE);
                    c.moveTo(32, y - 9);
                    c.lineTo(w - 32, y - 9);
                    c.stroke();
                    y -= 26;
                }

                y -= 8;
                String paidTo = properties.bankName() == null ? null
                        : "Paid to " + properties.bankName() + (properties.accountNumber() == null ? "" : " · " + properties.accountNumber())
                        + (properties.accountName() == null ? "" : " · " + properties.accountName());
                if (paidTo != null && r.getMethod() == PaymentMethod.BANK_TRANSFER) {
                    text(c, regular, 8, MUTED, 32, y, fit(regular, 8, paidTo, w - 64));
                    y -= 14;
                }
                text(c, regular, 8, MUTED, 32, y, "Keep this receipt. Tin HQ uses its number to look up the payment if there's a question about it.");
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PDFont font(PDDocument doc, String path) throws IOException {
        try (InputStream in = ReceiptPdf.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing font " + path);
            return PDType0Font.load(doc, in);
        }
    }

    /** ₦ when the font has it, otherwise NGN. */
    private static String money(PDFont font, long amount) {
        String text = Naira.format(amount);
        try {
            font.encode(text);
            return text;
        } catch (IllegalArgumentException | IOException e) {
            return text.replace("₦", "NGN ").replace("−", "-");
        }
    }

    private static String fit(PDFont font, float size, String text, float max) throws IOException {
        String t = text;
        while (t.length() > 3 && width(font, size, t) > max) t = t.substring(0, t.length() - 2);
        return t.equals(text) ? t : t + "…";
    }

    private static float width(PDFont font, float size, String text) throws IOException {
        return font.getStringWidth(text) / 1000 * size;
    }

    private static void text(PDPageContentStream c, PDFont font, float size, float[] rgb, float x, float y, String text) throws IOException {
        c.beginText();
        c.setFont(font, size);
        c.setNonStrokingColor(rgb[0], rgb[1], rgb[2]);
        c.newLineAtOffset(x, y);
        c.showText(text);
        c.endText();
    }

    private static void fill(PDPageContentStream c, float[] rgb) throws IOException {
        c.setNonStrokingColor(rgb[0], rgb[1], rgb[2]);
    }

    private static void stroke(PDPageContentStream c, float[] rgb) throws IOException {
        c.setStrokingColor(rgb[0], rgb[1], rgb[2]);
        c.setLineWidth(0.5f);
    }
}
