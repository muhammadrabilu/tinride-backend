package com.tinride.commission;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where drivers pay commission (shown on the app's Commission screen and the receipts) and where payment proofs and
 * receipts are kept.
 *
 * @param bankName      TIN_BANK_NAME, e.g. "Jaiz Bank"
 * @param accountNumber TIN_BANK_ACCOUNT_NUMBER
 * @param accountName   TIN_BANK_ACCOUNT_NAME, e.g. "Gaskiya Solution Limited"
 * @param filesDir      FILES_DIR: drivers' uploaded proofs (a Docker volume in compose)
 */
@ConfigurationProperties("tinride.commission")
public record CommissionProperties(String bankName, String accountNumber, String accountName, String filesDir) {

    public CommissionProperties {
        if (filesDir == null || filesDir.isBlank()) filesDir = "data/files";
        bankName = blankToNull(bankName);
        accountNumber = blankToNull(accountNumber);
        accountName = blankToNull(accountName);
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
