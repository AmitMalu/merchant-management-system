package com.project2.ism.util;

/**
 * Cleans text that came from an Excel sheet before it is saved or sent on.
 *
 * Some vendor exports write Excel's "this cell is text" apostrophe into the value itself ('KFI738,
 * '7405252094), and sheets can also carry invisible characters (non-breaking space, zero-width space, BOM)
 * at the ends of a cell. The CSV upload already drops the apostrophe; this does the same for Excel.
 *
 * Only the START and END of a value are cleaned. A character inside a value is never touched, so a name
 * like D'Souza, an amount like 1,500.00 or a date like 26/11/2026 stay exactly as they are.
 */
public final class IdText {

    private IdText() {
    }

    /** The text without surrounding spaces, invisible characters or apostrophes; null stays null. */
    public static String strip(String raw) {
        if (raw == null) {
            return null;
        }
        int start = 0;
        int end = raw.length();
        while (start < end && isJunk(raw.charAt(start))) {
            start++;
        }
        while (end > start && isJunk(raw.charAt(end - 1))) {
            end--;
        }
        return raw.substring(start, end);
    }

    private static boolean isJunk(char c) {
        return c == '\'' || c == '‘' || c == '’'          // apostrophe, curly apostrophes
                || Character.isWhitespace(c) || Character.isISOControl(c)
                || c == ' ' || c == ' ' || c == ' '   // non-breaking spaces
                || c == '​' || c == '‌' || c == '‍'   // zero-width characters
                || c == '﻿';                                    // byte order mark
    }
}
