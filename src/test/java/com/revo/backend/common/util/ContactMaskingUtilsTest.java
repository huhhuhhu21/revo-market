package com.revo.backend.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ContactMaskingUtilsTest {

    @Test
    void shouldReturnNullForNullOrBlankInput() {
        assertNull(ContactMaskingUtils.maskPhone(null));
        assertNull(ContactMaskingUtils.maskPhone(""));
        assertNull(ContactMaskingUtils.maskPhone("   "));
    }

    @Test
    void shouldMaskVietnamPlus84PhoneWhenLengthAtLeast6() {
        assertEquals("+84******78", ContactMaskingUtils.maskPhone("+84912345678"));
        assertEquals("+84******23", ContactMaskingUtils.maskPhone("+84123"));
        assertEquals("+84******78", ContactMaskingUtils.maskPhone("  +84912345678  "));
    }

    @Test
    void shouldMaskStandardPhoneWhenLengthAtLeast5() {
        assertEquals("09******78", ContactMaskingUtils.maskPhone("0912345678"));
        assertEquals("12******45", ContactMaskingUtils.maskPhone("12345"));
        assertEquals("09******78", ContactMaskingUtils.maskPhone("  0912345678  "));
    }

    @Test
    void shouldMaskShortStringsAsFourAsterisks() {
        assertEquals("****", ContactMaskingUtils.maskPhone("1234"));
        assertEquals("****", ContactMaskingUtils.maskPhone("12"));
        assertEquals("****", ContactMaskingUtils.maskPhone("9"));
    }
}
