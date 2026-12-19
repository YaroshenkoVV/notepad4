package com.android.demo.notepad4;

import android.content.Context;

/**
 * Заглушка: реальная реализация (пиннинг заметок на виджет домашнего экрана) — фаза «Виджет».
 * Сигнатуры совпадают с вызовами оригинала (NotesDb, NoteEdit, NoteWidget).
 */
public class WidgetController {

    public static void pin(Context context, long noteId, String title, int position) {
        // TODO: фаза C
    }

    public static void unpin(Context context, long noteId) {
        // TODO: фаза C
    }

    public static void updateTitle(Context context, long noteId, String title) {
        // TODO: фаза C
    }
}
