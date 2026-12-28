package com.project2.ism.Service;

import java.util.regex.Pattern;

/** The account holder's email and mobile, checked and tidied. Throws with a message the merchant can read. */
public final class BeneficiaryContact {

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern MOBILE = Pattern.compile("^[6-9]\\d{9}$");

    private BeneficiaryContact() {
    }

    public static String email(String email) {
        String value = email == null ? "" : email.trim();
        if (value.length() > 100 || !EMAIL.matcher(value).matches()) {
            throw new IllegalArgumentException("Enter a valid email of the account holder.");
        }
        return value;
    }

    public static String mobile(String mobileNumber) {
        String value = mobileNumber == null ? "" : mobileNumber.trim();
        if (!MOBILE.matcher(value).matches()) {
            throw new IllegalArgumentException("Enter a valid 10-digit mobile number of the account holder.");
        }
        return value;
    }
}
