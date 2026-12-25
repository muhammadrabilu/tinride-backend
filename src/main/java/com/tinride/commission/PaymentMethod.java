package com.tinride.commission;

public enum PaymentMethod {
    BANK_TRANSFER("Bank transfer"),
    CASH("Cash at the Tin HQ office"),
    /** Undoes an approved payment that was a mistake (a new entry; the old receipt stays). */
    REVERSAL("Reversal");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
