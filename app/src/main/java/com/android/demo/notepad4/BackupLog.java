package com.android.demo.notepad4;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Простой журнал операций с бекапами (beta12).
 * Пишет строки с меткой времени во внутренний файл backup_log.txt
 * (приватная память приложения, переживает переустановку только вместе
 * с приложением). Кнопка «Сбросить логи» выгружает файл в папку копий
 * как txt и очищает журнал.
 */
public final class BackupLog {

    private static final SimpleDateFormat TS =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private BackupLog() {
    }

    public static File logFile(Context ctx) {
        return new File(ctx.getFilesDir(), "backup_log.txt");
    }

    /** Запись строки в журнал. Никогда не бросает исключений. */
    public static void log(Context ctx, String msg) {
        try {
            try (FileWriter fw = new FileWriter(logFile(ctx), true)) {
                fw.write(TS.format(new Date()) + "  " + msg + "\n");
            }
        } catch (Exception ignored) {
            // логирование не должно ронять приложение
        }
    }

    /**
     * Копия файла журнала в папку с бекапами.
     *
     * @param treeUri SAF-дерево папки копий (может быть null — тогда MediaStore)
     */
    public static String exportTo(Context ctx, String targetName, android.net.Uri treeUri)
            throws Exception {
        File src = logFile(ctx);
        if (!src.exists() || src.length() == 0) {
            throw new IllegalStateException("журнал пуст");
        }
        // 1. SAF-дерево (если папка подключена)
        if (treeUri != null && !BackupManager.isLegacy()) {
            try {
                android.net.Uri doc = android.provider.DocumentsContract.createDocument(
                        ctx.getContentResolver(), treeUri, "text/plain", targetName);
                if (doc != null) {
                    try (InputStream in = new FileInputStream(src);
                         OutputStream out = ctx.getContentResolver().openOutputStream(doc)) {
                        if (out != null) {
                            copy(in, out);
                            return targetName;
                        }
                    }
                }
            } catch (Exception ignored) {
                // папка не сработала — падаем на MediaStore
            }
        }
        // 2. MediaStore: Documents/notes4
        if (!BackupManager.isLegacy()) {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME, targetName);
            cv.put(android.provider.MediaStore.Files.FileColumns.MIME_TYPE, "text/plain");
            cv.put(android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH,
                    BackupManager.REL_DIR);
            android.net.Uri uri = ctx.getContentResolver().insert(
                    android.provider.MediaStore.Files.getContentUri("external"), cv);
            if (uri != null) {
                try (InputStream in = new FileInputStream(src);
                     OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
                    if (out != null) {
                        copy(in, out);
                        return targetName;
                    }
                }
            }
        }
        throw new IllegalStateException("не удалось выгрузить журнал");
    }

    /** Очистка журнала. */
    public static void clear(Context ctx) {
        try {
            //noinspection ResultOfMethodCallIgnored
            logFile(ctx).delete();
        } catch (Exception ignored) {
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }
}
