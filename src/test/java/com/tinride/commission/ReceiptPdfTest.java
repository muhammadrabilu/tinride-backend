package com.tinride.commission;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** The receipt PDF has everything needed in a dispute, in naira. (target/receipt-sample.pdf to look at.) */
class ReceiptPdfTest {

    @Test
    void aReceiptShowsThePaymentInFull() throws Exception {
        PaymentReceipt r = new PaymentReceipt(UUID.randomUUID(), UUID.randomUUID(), "Ibrahim Yakubu", "+2349060001234", "TR-JOS-00012",
                5200, PaymentMethod.BANK_TRANSFER, 5200, 0, "Aisha Bello (+2349091110001)", Instant.parse("2027-01-04T09:30:00Z"), null, null);
        setNumber(r, 123);
        byte[] pdf = new ReceiptPdf(new CommissionProperties("Jaiz Bank", "0123456789", "Gaskiya Solution Limited", null)).render(r);
        Files.write(Path.of("target/receipt-sample.pdf"), pdf);
        try (var doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("TR-PAY-000123", "₦5,200", "Ibrahim Yakubu", "TR-JOS-00012", "Bank transfer",
                    "4 January 2027, 10:30 AM", "Aisha Bello", "Jaiz Bank · 0123456789");
        }
    }

    private static void setNumber(PaymentReceipt r, long number) throws Exception {
        var f = PaymentReceipt.class.getDeclaredField("number");
        f.setAccessible(true);
        f.set(r, number);
    }
}
