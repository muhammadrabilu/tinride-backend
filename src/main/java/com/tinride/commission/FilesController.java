package com.tinride.commission;

import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receipts and payment proofs by signed link (SignedLinks): no login, so they open in a browser or the phone's PDF
 * viewer; only links the API handed out, for a day.
 */
@RestController
@RequestMapping("/files")
public class FilesController {

    private final CommissionService commission;
    private final SignedLinks links;
    private final ReceiptPdf pdf;

    public FilesController(CommissionService commission, SignedLinks links, ReceiptPdf pdf) {
        this.commission = commission;
        this.links = links;
        this.pdf = pdf;
    }

    @GetMapping("/receipts/{label}.pdf")
    public ResponseEntity<byte[]> receipt(@PathVariable String label, @RequestParam("e") long expires, @RequestParam("s") String signature) {
        if (!links.valid("/files/receipts/" + label + ".pdf", expires, signature)) return expired();
        PaymentReceipt r = commission.receipt(label);
        if (r == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(label + ".pdf").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(pdf.render(r));
    }

    @GetMapping("/proofs/{paymentId}")
    public ResponseEntity<byte[]> proof(@PathVariable UUID paymentId, @RequestParam("e") long expires, @RequestParam("s") String signature) {
        if (!links.valid("/files/proofs/" + paymentId, expires, signature)) return expired();
        Object[] file = commission.proof(paymentId);
        if (file == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType((String) file[1]))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body((byte[]) file[0]);
    }

    private static ResponseEntity<byte[]> expired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.TEXT_PLAIN)
                .body("This link has expired. Open the receipt again from the app.".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
