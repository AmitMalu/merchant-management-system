package com.project2.ism.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IdTextTest {

    @Test
    void strip_dropsTheApostropheAnExcelSheetAdds_atTheStartOrEnd() {
        assertEquals("KFI738", IdText.strip("'KFI738"));
        assertEquals("7405252094", IdText.strip("  '7405252094 "));
        assertEquals("KFI738", IdText.strip("KFI738'"));
        assertEquals("KFI738", IdText.strip("‘KFI738’"));      // curly apostrophes
        assertEquals("KFI738", IdText.strip("''KFI738"));
        assertEquals("KFI738", IdText.strip("KFI738"));
    }

    @Test
    void strip_dropsInvisibleCharactersAtTheEnds() {
        assertEquals("KFI738", IdText.strip(" KFI738"));            // non-breaking space
        assertEquals("KFI738", IdText.strip("​'KFI738​"));    // zero-width space
        assertEquals("KFI738", IdText.strip("﻿KFI738"));            // byte order mark
        assertEquals("KFI738", IdText.strip("KFI738\t\r\n"));
    }

    @Test
    void strip_neverTouchesTheMiddleOfAValue() {
        assertEquals("D'Souza & Sons", IdText.strip("'D'Souza & Sons"));
        assertEquals("1,500.00", IdText.strip("1,500.00"));
        assertEquals("26/11/2026 10:00", IdText.strip("26/11/2026 10:00"));
        assertEquals("XXXX-1234", IdText.strip("XXXX-1234"));
        assertEquals("a@b.com", IdText.strip("a@b.com"));
        assertEquals("AB'12", IdText.strip("AB'12"));
    }

    @Test
    void strip_handlesNullAndEmpty() {
        assertNull(IdText.strip(null));
        assertEquals("", IdText.strip(""));
        assertEquals("", IdText.strip("'"));
        assertEquals("", IdText.strip(" ' '"));
    }
}
