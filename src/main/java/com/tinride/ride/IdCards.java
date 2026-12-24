package com.tinride.ride;

import com.tinride.auth.Hashing;
import org.springframework.stereotype.Component;

/**
 * The QR on a driver's ID card: the card number and a keyed hash of it ("TR-JOS-00001.3f9a…"), so it names no
 * personal details and can't be made up for another card.
 */
@Component
public class IdCards {

    private final Hashing hashing;

    public IdCards(Hashing hashing) {
        this.hashing = hashing;
    }

    public String qr(String idNumber) {
        return idNumber + "." + hashing.hash("id-card:" + idNumber).substring(0, 16);
    }

    /** The card number in a genuine QR, or null. */
    public String idNumberIn(String code) {
        if (code == null) return null;
        String c = code.trim();
        int dot = c.lastIndexOf('.');
        if (dot <= 0) return null;
        String idNumber = c.substring(0, dot);
        return qr(idNumber).equals(c) ? idNumber : null;
    }
}
