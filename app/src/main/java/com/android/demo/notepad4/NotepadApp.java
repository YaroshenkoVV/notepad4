package com.android.demo.notepad4;

import android.app.Application;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.PreferenceManager;

import com.google.android.material.color.DynamicColors;

/**
 * Точка входа приложения.
 * Material You: на Android 12+ палитра M3 генерируется из обоев устройства.
 * Тема (системная/светлая/тёмная) применяется из настроек до создания активностей.
 */
public class NotepadApp extends Application {

    /** Применяет режим night по значению из настройки "theme" (system/light/dark). */
    public static void applyTheme(String mode) {
        int m;
        switch (mode == null ? "system" : mode) {
            case "light":
                m = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case "dark":
                m = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            default:
                m = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }
        AppCompatDelegate.setDefaultNightMode(m);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        DynamicColors.applyToActivitiesIfAvailable(this);
        applyTheme(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("theme", "system"));
    }
}
