package com.android.demo.notepad4;

/** Ошибка шифрования/расшифровки заметки (аналог оригинального CryptoHelperException). */
public class CryptoHelperException extends Exception {
    public CryptoHelperException(String message) {
        super(message);
    }

    public CryptoHelperException(String message, Throwable cause) {
        super(message, cause);
    }
}
