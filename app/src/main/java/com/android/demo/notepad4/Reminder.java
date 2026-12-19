package com.android.demo.notepad4;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Заглушка: реальная реализация (alarm → уведомление → NoteEdit) — фаза «Напоминания».
 * alertIntent() уже использует FLAG_IMMUTABLE (требование API 31+).
 */
public class Reminder extends BroadcastReceiver {

    public static final String EXTRA_NOTE_ID = "note_id";
    public static final String EXTRA_NOTE_TITLE = "note_title";

    @Override
    public void onReceive(Context context, Intent intent) {
        // TODO: фаза C — NotificationCompat + канал уведомлений
    }

    public static PendingIntent alertIntent(Context context, long noteId, String title) {
        Intent i = new Intent(context, Reminder.class);
        i.setAction("com.android.demo.notepad4.ALERT");
        Bundle b = new Bundle();
        b.putLong(EXTRA_NOTE_ID, noteId);
        b.putString(EXTRA_NOTE_TITLE, title);
        i.putExtras(b);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, (int) noteId, i, flags);
    }
}
