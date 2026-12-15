package com.project2.ism.util;

import java.security.SecureRandom;

/**
 * Random temporary password for a new or reset employee: 12 characters with upper case, lower case, a digit and
 * a special character (the same rules the login password pattern asks for). Nothing about the user is used,
 * so it cannot be guessed from a mobile number or name.
 */
public final class TemporaryPassword {

    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";   // no I, O
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";  // no l
    private static final String DIGITS = "23456789";                   // no 0, 1
    private static final String SPECIAL = "@#$%&*!?";
    private static final String ALL = UPPER + LOWER + DIGITS + SPECIAL;
    private static final int LENGTH = 12;

    private static final SecureRandom RANDOM = new SecureRandom();

    private TemporaryPassword() {
    }

    public static String generate() {
        char[] chars = new char[LENGTH];
        chars[0] = pick(UPPER);
        chars[1] = pick(LOWER);
        chars[2] = pick(DIGITS);
        chars[3] = pick(SPECIAL);
        for (int i = 4; i < LENGTH; i++) {
            chars[i] = pick(ALL);
        }
        // shuffle so the required characters are not always at the start
        for (int i = LENGTH - 1; i > 0; i--) {
            int j = RANDOM.nextInt(i + 1);
            char tmp = chars[i];
            chars[i] = chars[j];
            chars[j] = tmp;
        }
        return new String(chars);
    }

    private static char pick(String from) {
        return from.charAt(RANDOM.nextInt(from.length()));
    }
}
