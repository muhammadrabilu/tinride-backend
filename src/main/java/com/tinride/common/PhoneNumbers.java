package com.tinride.common;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * Nigerian mobile numbers, checked the same way as the phone app (isNigerianMobile in its shared module): 10 digits
 * after +234 starting 70, 71, 80, 81, 90 or 91. Stored and compared as +2348031234567.
 */
public final class PhoneNumbers {

    private static final Pattern MOBILE = Pattern.compile("[789][01]\\d{8}");

    private PhoneNumbers() {
    }

    /** "+234 803 123 4567", "08031234567" or "8031234567" → "+2348031234567"; a 400 for anything else. */
    public static String normalize(String input) {
        String digits = input == null ? "" : input.replaceAll("\\D", "");
        if (digits.length() == 13 && digits.startsWith("234")) digits = digits.substring(3);
        else if (digits.startsWith("0")) digits = digits.substring(1);
        if (!MOBILE.matcher(digits).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Enter a Nigerian mobile number. It starts with 070, 080, 081, 090 or 091.");
        }
        return "+234" + digits;
    }
}
