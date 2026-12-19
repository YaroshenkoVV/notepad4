package com.android.demo.notepad4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * Проверка CryptoHelper.
 *
 * ВНИМАНИЕ: векторы СИНТЕТИЧЕСКИЕ — реальные данные пользователя в проекте
 * не хранятся (старые golden-векторы удалены из соображений безопасности;
 * совместимость со старой БД была подтверждена байт-в-байт на alpha1).
 */
public class CryptoHelperTest {

    private static final String PASSWORD = "test-pass-\u043f\u0430\u0440\u043e\u043b\u044c-42";
    private static final String PLAINTEXT =
            "\u0422\u0435\u0441\u0442\u043e\u0432\u0430\u044f \u0437\u0430\u043c\u0435\u0442\u043a\u0430 123\n"
                    + "\u0432\u0442\u043e\u0440\u0430\u044f \u0441\u0442\u0440\u043e\u043a\u0430 \u2014 \u043a\u043b\u044e\u0447\u0438: 42, abc\n";

    @Test
    public void roundTrip_encryptThenDecrypt() throws Exception {
        CryptoHelper crypto = new CryptoHelper();
        crypto.setPassword(PASSWORD);
        String ct = crypto.encrypt(PLAINTEXT);
        assertTrue("Шифртекст должен быть hex", CryptoHelper.isHexString(ct));

        CryptoHelper crypto2 = new CryptoHelper();
        crypto2.setPassword(PASSWORD);
        assertEquals("Расшифровка должна вернуть исходный текст байт-в-байт",
                PLAINTEXT, crypto2.decrypt(ct));
        assertTrue(crypto2.getStatus());
    }

    @Test
    public void encrypt_isDeterministic_forSamePassword() throws Exception {
        // CBC + IV, производный только от пароля и соли → детерминированность (схема оригинала)
        CryptoHelper a = new CryptoHelper();
        a.setPassword(PASSWORD);
        CryptoHelper b = new CryptoHelper();
        b.setPassword(PASSWORD);
        assertEquals("Один пароль + один текст = один шифртекст",
                a.encrypt(PLAINTEXT), b.encrypt(PLAINTEXT));

        CryptoHelper c = new CryptoHelper();
        c.setPassword(PASSWORD + "-other");
        assertNotEquals("Другой пароль = другой шифртекст",
                a.encrypt(PLAINTEXT), c.encrypt(PLAINTEXT));
    }

    @Test
    public void wrongPassword_throwsCryptoHelperException() throws Exception {
        CryptoHelper crypto = new CryptoHelper();
        crypto.setPassword(PASSWORD);
        String ct = crypto.encrypt(PLAINTEXT);

        CryptoHelper bad = new CryptoHelper();
        bad.setPassword("zavomo-lozhnyj-parol");
        try {
            bad.decrypt(ct);
            fail("Расшифровка с неверным паролем должна бросать CryptoHelperException");
        } catch (CryptoHelperException expected) {
            assertFalse("getStatus() должен быть false после ошибки", bad.getStatus());
        }
    }

    @Test
    public void decrypt_withoutSetPassword_throwsCryptoHelperException() {
        CryptoHelper crypto = new CryptoHelper();
        try {
            crypto.decrypt("00112233445566778899aabbccddeeff00112233");
            fail("Без setPassword должен бросаться CryptoHelperException");
        } catch (CryptoHelperException expected) {
            // OK
        }
    }

    @Test
    public void encrypt_withoutPassword_throwsCryptoHelperException() {
        // Люк оригинала (дефолтный пароль "password") убран: шифрование без пароля запрещено
        CryptoHelper crypto = new CryptoHelper();
        try {
            crypto.encrypt("test");
            fail("Без setPassword encrypt() должен бросать CryptoHelperException");
        } catch (CryptoHelperException expected) {
            // OK
        }
    }

    @Test
    public void hexUtilities_matchOriginalBehaviour() {
        byte[] b = {0x00, 0x01, (byte) 0xFF, (byte) 0xFC, 0x76, (byte) 0x80,
                (byte) 0xAE, (byte) 0xFD, (byte) 0x82, (byte) 0xBE, (byte) 0xEE, 0x7F};
        String hex = CryptoHelper.toHexString(b);
        assertEquals("0001fffc7680aefd82beee7f", hex);
        assertArrayEquals(b, CryptoHelper.hexStringToBytes(hex + "\n "));
        assertTrue(CryptoHelper.isHexString(hex));
        // Каприз оригинала: нужны И цифры, И буквы; длина >= 16
        assertFalse(CryptoHelper.isHexString("0000000000000000"));
        assertTrue(CryptoHelper.isHexString("00112233445566778899aabbccddeeff00112233"));
    }
}
