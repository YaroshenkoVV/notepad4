package com.android.demo.notepad4;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Шифрование/расшифровка заметок. Порт CryptoHelper из com.android.demo.notepad3.
 *
 * Схема (совместимость байт-в-байт проверена на реальных данных):
 *   KDF: OpenSSL EVP_BytesToKey, MD5, число итераций фактически = 1.
 *        (Оригинал передавал PBEParameterSpec(salt, 20) в Bouncy Castle, но её
 *        OpenSSLPBEParametersGenerator игнорирует count — он зафиксирован на 1.)
 *        D1 = MD5(password || salt)        -> AES-128 ключ (16 байт)
 *        D2 = MD5(D1 || password || salt)  -> IV (16 байт)
 *   Cipher: AES/CBC/PKCS5Padding
 *   Хранение: шифртекст в нижнем регистре hex в колонке "body" таблицы notes, mode=1.
 *   Шифрование детерминировано (IV фиксирован для пароля), поэтому
 *   encrypt(plaintext) воспроизводит исходный hex из старой БД.
 *
 * Отличия от оригинала (осознанные):
 *   - Нет зависимости от Bouncy Castle: провайдер "BC" отсутствует в современных
 *     Android, а вся схема выражается на стандартном javax.crypto.
 *   - Любая ошибка расшифровки (включая BadPadding) оборачивается в CryptoHelperException.
 *   - mode=2 (PBEWithSHA1And256BitAES-CBC-BC) не поддерживается: в оригинале он
 *     недостижим из UI (NoteEdit всегда создавал CryptoHelper(1)).
 */
public class CryptoHelper {

    public static final int EncryptionMedium = 1;
    public static final int EncryptionStrong = 2;

    /** Зашитый соль оригинала: {-4,118,-128,-82,-3,-126,-66,-18} */
    private static final byte[] SALT = {
            (byte) 0xFC, 0x76, (byte) 0x80, (byte) 0xAE,
            (byte) 0xFD, (byte) 0x82, (byte) 0xBE, (byte) 0xEE
    };

    private static final String TRANSFORMATION = "AES/CBC/PKCS5Padding";
    private static final int KEY_LEN = 16;   // AES-128
    private static final int IV_LEN = 16;

    private final int strength;
    private String password;
    private boolean status;

    public CryptoHelper() {
        this(EncryptionMedium);
    }

    public CryptoHelper(int strength) {
        if (strength == EncryptionStrong) {
            throw new IllegalArgumentException(
                    "Legacy strong mode (PBEWithSHA1And256BitAES-CBC-BC) is not supported in this build");
        }
        this.strength = strength;
    }

    public void setPassword(String pass) {
        this.password = pass;
    }

    public boolean getStatus() {
        return status;
    }

    /** Шифрует текст, возвращает hex (нижний регистр). */
    public String encrypt(String plaintext) throws CryptoHelperException {
        if (password == null) {
            // Люк оригинала (encrypt с null-паролем подставлял публичный "password")
            // сознательно убран: шифрование без пароля запрещено
            throw new CryptoHelperException("encrypt(): password is not set");
        }
        try {
            byte[] keyIv = deriveKeyAndIv(password.getBytes(StandardCharsets.UTF_8));
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(keyIv, 0, KEY_LEN, "AES"),
                    new IvParameterSpec(keyIv, KEY_LEN, IV_LEN));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            status = true;
            return toHexString(ct);
        } catch (Exception e) {
            status = false;
            throw new CryptoHelperException("encrypt(): " + e, e);
        }
    }

    /** Расшифровывает hex из колонки body. Бросает CryptoHelperException при неверном пароле. */
    public String decrypt(String hexBody) throws CryptoHelperException {
        if (password == null) {
            throw new CryptoHelperException("Must call setPassword before running decrypt.");
        }
        if (hexBody == null || hexBody.isEmpty()) {
            status = true;
            return "";
        }
        try {
            byte[] keyIv = deriveKeyAndIv(password.getBytes(StandardCharsets.UTF_8));
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(keyIv, 0, KEY_LEN, "AES"),
                    new IvParameterSpec(keyIv, KEY_LEN, IV_LEN));
            byte[] pt = cipher.doFinal(hexStringToBytes(hexBody));
            status = true;
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            status = false;
            throw new CryptoHelperException("decrypt(): " + e, e);
        }
    }

    /**
     * EVP_BytesToKey (MD5, count=1): D1 = MD5(pass||salt) = key; D2 = MD5(D1||pass||salt) = iv.
     * @return 32 байта: key(16) || iv(16)
     */
    private static byte[] deriveKeyAndIv(byte[] pass) throws NoSuchAlgorithmException {
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        md5.update(pass);
        md5.update(SALT);
        byte[] d1 = md5.digest();
        md5.reset();
        md5.update(d1);
        md5.update(pass);
        md5.update(SALT);
        byte[] d2 = md5.digest();
        byte[] out = new byte[KEY_LEN + IV_LEN];
        System.arraycopy(d1, 0, out, 0, KEY_LEN);
        System.arraycopy(d2, 0, out, KEY_LEN, IV_LEN);
        return out;
    }

    // ===== Утилиты, совместимые с API оригинала =====

    public static byte[] md5String(String s) throws NoSuchAlgorithmException {
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        return md5.digest(s.getBytes(StandardCharsets.UTF_8));
    }

    public static String toHexString(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static byte[] hexStringToBytes(String hex) {
        String s = hex.replaceAll("\s", ""); // NoteEdit оригинала убирал пробелы перед разбором
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /** Как в оригинале: длина >= 16, только hex-символы, и есть и цифры, и буквы. */
    public static boolean isHexString(String s) {
        if (s == null || s.length() < 16) {
            return false;
        }
        boolean hasDigit = false;
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                hasDigit = true;
            } else if ((c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
                hasLetter = true;
            } else {
                return false;
            }
        }
        return hasDigit && hasLetter;
    }

    /** Оставлен для совместимости API (в приложении не использовался). */
    public static String generateMasterKey() {
        try {
            javax.crypto.KeyGenerator kg = javax.crypto.KeyGenerator.getInstance("AES");
            kg.init(256);
            return toHexString(kg.generateKey().getEncoded());
        } catch (Exception e) {
            return null;
        }
    }
}
