package com.android.demo.notepad4;

import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Восстановление базы заметок из файла, выбранного пользователем (SAF).
 * Подменяет databases/data выбранным файлом после проверки (наличие таблицы notes).
 *
 * ВАЖНО: вызывающий код обязан закрыть NotesDb до restoreTo() и открыть заново после.
 */
public final class DbRestore {

    private DbRestore() {
    }

    public static void restoreTo(Context ctx, Uri source) throws IOException, SQLException {
        File target = ctx.getDatabasePath("data");
        File dir = target.getParentFile();
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Не удаётся создать каталог баз данных: " + dir);
        }
        File tmp = new File(dir, "data.restore-tmp");
        try {
            // 1. Копируем выбранный файл во временный
            try (InputStream in = ctx.getContentResolver().openInputStream(source);
                 OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) {
                    throw new IOException("Не удаётся открыть выбранный файл");
                }
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            // 2. Проверяем, что это база заметок
            SQLiteDatabase check = SQLiteDatabase.openDatabase(
                    tmp.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            try {
                Cursor c = check.rawQuery("SELECT COUNT(*) FROM notes", null);
                try {
                    if (!c.moveToFirst()) {
                        throw new SQLException("Файл не является базой заметок (нет таблицы notes)");
                    }
                } finally {
                    c.close();
                }
            } finally {
                check.close();
            }
            // 3. Меняем файлы местами
            for (String suffix : new String[]{"", "-journal", "-wal", "-shm"}) {
                File f = new File(dir, "data" + suffix);
                if (f.exists() && !f.delete()) {
                    throw new IOException("Не удаляется старая база: " + f);
                }
            }
            if (!tmp.renameTo(target)) {
                throw new IOException("Не удаётся положить восстановленную базу на место");
            }
        } catch (IOException | SQLException e) {
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            throw e;
        }
    }
}
