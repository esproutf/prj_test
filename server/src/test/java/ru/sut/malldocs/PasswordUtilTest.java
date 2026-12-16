package ru.sut.malldocs;

import org.junit.jupiter.api.Test;
import ru.sut.malldocs.util.PasswordUtil;

import static org.junit.jupiter.api.Assertions.*;

class PasswordUtilTest {

    @Test
    void hashesAndVerifiesPasswordWithBcrypt() {
        String hash = PasswordUtil.hashPassword("admin123");
        assertNotEquals("admin123", hash);
        assertTrue(hash.startsWith("$2"));
        assertTrue(PasswordUtil.verifyPassword("admin123", hash));
        assertFalse(PasswordUtil.verifyPassword("wrong", hash));
    }
}
