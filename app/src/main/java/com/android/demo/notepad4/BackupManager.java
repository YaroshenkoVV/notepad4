package com.android.demo.notepad4;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Резервные копии базы заметок (beta3).
 *
 * Формат: папка «Документы/notes4», файлы «гггг-мм-дд-чч-мм-ss.bkpnt4»
 * (при автоматической копии — суффикс «_auto» перед расширением).
 * Файл — сырая копия SQLite-базы, совместима с DbRestore.
 *
 * API 29+: запись через MediaStore (без разрешений);
 * API 24–28: прямая запись в общую папку Documents (нужно разрешение).
 */
public final class BackupManager {

    public static final String DIR_NAME = "notes4";
    public static final String REL_DIR = Environment.DIRECTORY_DOCUMENTS + "/" + DIR_NAME;
    public static final String EXT = ".bkpnt4";

    private static final SimpleDateFormat NAME_FORMAT =
            new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US);

    /** Одна копия: MediaStore-URI (API 29+) либо File (старые API). */
    public static final class BackupInfo {
        public final Uri uri;    // null для legacy-режима
        public final File file;  // null для MediaStore-режима
        public final String name;
        public final long size;
        public final long dateMs;

        BackupInfo(Uri uri, File file, String name, long size, long dateMs) {
            this.uri = uri;
            this.file = file;
            this.name = name;
            this.size = size;
            this.dateMs = dateMs;
        }
    }

    private BackupManager() {
    }

    public static boolean isLegacy() {
        return Build.VERSION.SDK_INT < 29;
    }

    /** Каталог копий на старых API (прямой доступ к файлам). */
    public static File legacyDir() {
        return new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                DIR_NAME);
    }

    /** Список копий, отсортированный по дате (новые сверху). */
    public static List<BackupInfo> list(Context ctx) throws IOException {
        List<BackupInfo> out = new ArrayList<>();
        if (isLegacy()) {
            File[] files = legacyDir().listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(EXT)) {
                        out.add(new BackupInfo(null, f, f.getName(),
                                f.length(), f.lastModified()));
                    }
                }
            }
        } else {
            try (Cursor c = ctx.getContentResolver().query(
                    MediaStore.Files.getContentUri("external"),
                    new String[]{MediaStore.Files.FileColumns._ID,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.SIZE,
                            MediaStore.Files.FileColumns.DATE_ADDED},
                    // фильтр только по имени: на части устройств RELATIVE_PATH
                    // может быть заполнен нестандартно, а на Android 11+ запрос
                    // и так возвращает лишь файлы самого приложения
                    MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE ?",
                    new String[]{"%" + EXT},
                    MediaStore.Files.FileColumns.DATE_ADDED + " DESC")) {
                if (c != null) {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        out.add(new BackupInfo(
                                Uri.withAppendedPath(MediaStore.Files.getContentUri("external"),
                                        String.valueOf(id)),
                                null,
                                c.getString(1),
                                c.getLong(2),
                                c.getLong(3) * 1000L));
                    }
                }
            }
        }
        out.sort(new Comparator<BackupInfo>() {
            @Override
            public int compare(BackupInfo a, BackupInfo b) {
                return Long.compare(b.dateMs, a.dateMs);
            }
        });
        return out;
    }

    /**
     * Создаёт копию текущей базы.
     *
     * @param auto true — в конец имени добавляется «_auto» (страховочная копия
     *             перед восстановлением)
     */
    public static BackupInfo create(Context ctx, boolean auto) throws IOException {
        return create(ctx, auto, null);
    }

    /**
     * @param treeUri SAF-дерево папки копий (если подключено): пишем напрямую
     *                через того же провайдера, из которого читаем — симметрия.
     *                При любой ошибке — откат на MediaStore.
     */
    public static BackupInfo create(Context ctx, boolean auto, Uri treeUri) throws IOException {
        File db = ctx.getDatabasePath(NotesDb.DATABASE_NAME);
        if (!db.exists()) {
            throw new IOException("База ещё не создана");
        }
        String name = NAME_FORMAT.format(new Date()) + (auto ? "_auto" : "") + EXT;
        if (treeUri != null && !isLegacy()) {
            try {
                Uri doc = DocumentsContract.createDocument(ctx.getContentResolver(),
                        treeUri, "application/octet-stream", name);
                if (doc != null) {
                    try (InputStream in = new FileInputStream(db);
                         OutputStream out = ctx.getContentResolver().openOutputStream(doc)) {
                        if (out == null) {
                            throw new IOException("нет потока вывода");
                        }
                        copy(in, out);
                    }
                    return new BackupInfo(doc, null, name, db.length(),
                            System.currentTimeMillis());
                }
            } catch (Exception ignored) {
                // SAF-запись не удалась — падаем на MediaStore
            }
        }
        if (isLegacy()) {
            File dir = legacyDir();
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("Не удаётся создать папку " + dir);
            }
            File out = new File(dir, name);
            try (InputStream in = new FileInputStream(db);
                 OutputStream os = new FileOutputStream(out)) {
                copy(in, os);
            }
            return new BackupInfo(null, out, name, out.length(), out.lastModified());
        }
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Files.FileColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.Files.FileColumns.MIME_TYPE, "application/octet-stream");
        cv.put(MediaStore.Files.FileColumns.RELATIVE_PATH, REL_DIR);
        Uri uri = ctx.getContentResolver().insert(MediaStore.Files.getContentUri("external"), cv);
        if (uri == null) {
            throw new IOException("MediaStore отклонил файл");
        }
        try (InputStream in = new FileInputStream(db);
             OutputStream out = ctx.getContentResolver().openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("Не удаётся открыть файл на запись");
            }
            copy(in, out);
        }
        // точный размер/дата — из MediaStore
        long size = 0;
        long date = System.currentTimeMillis();
        try (Cursor c = ctx.getContentResolver().query(uri,
                new String[]{MediaStore.Files.FileColumns.SIZE,
                        MediaStore.Files.FileColumns.DATE_ADDED},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                size = c.getLong(0);
                date = c.getLong(1) * 1000L;
            }
        }
        return new BackupInfo(uri, null, name, size, date);
    }

    /**
     * Список копий через SAF-дерево (ACTION_OPEN_DOCUMENT_TREE).
     * Работает даже когда MediaStore-индекс пуст (например, после
     * удаления/переустановки приложения записи индекса стираются,
     * а файлы в Documents/notes4 остаются).
     */
    private static final int TREE_MAX_DEPTH = 3;
    private static final int TREE_MAX_FILES = 500;

    public static List<BackupInfo> listViaTree(Context ctx, Uri treeUri) {
        return scanTreeDetailed(ctx, treeUri).files;
    }

    /** Результат обхода дерева с диагностикой: что реально вернул провайдер. */
    public static final class TreeScan {
        public final List<BackupInfo> files = new ArrayList<>();
        public int objectsSeen;                       // всего объектов в папке(+вложенных)
        public final List<String> sampleNames = new ArrayList<>(); // первые 5 имён без совпадения
        public String error;                          // если обход упал
    }

    public static TreeScan scanTreeDetailed(Context ctx, Uri treeUri) {
        TreeScan ts = new TreeScan();
        try {
            scanTree(ctx, treeUri, null, 0, ts);
        } catch (Exception e) {
            ts.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        ts.files.sort(new Comparator<BackupInfo>() {
            @Override
            public int compare(BackupInfo a, BackupInfo b) {
                return Long.compare(b.dateMs, a.dateMs);
            }
        });
        return ts;
    }

    /**
     * Рекурсивный обход SAF-дерева: ищем *.bkpnt4 в выбранной папке и во
     * вложенных (до TREE_MAX_DEPTH уровней) — на случай, если пользователь
     * выбрал Documents вместо Documents/notes4.
     *
     * @param rootDocId null — корень выбранного дерева, иначе id подпапки
     */
    private static void scanTree(Context ctx, Uri treeUri, String rootDocId,
                                 int depth, TreeScan ts) {
        if (depth > TREE_MAX_DEPTH || ts.files.size() > TREE_MAX_FILES) {
            return;
        }
        // ВАЖНО: только Uri-варианты *UsingTree. String-варианты на фреймворке
        // строят битый URI (вся tree-URI уходит в authority) — провайдер
        // отвечает null cursor. Корень — documentId самого дерева.
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri,
                rootDocId != null ? rootDocId : DocumentsContract.getTreeDocumentId(treeUri));
        try (Cursor c = ctx.getContentResolver().query(children,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        DocumentsContract.Document.COLUMN_MIME_TYPE},
                null, null, null)) {
            if (c == null) {
                if (ts.error == null) {
                    ts.error = "провайдер вернул null (cursor) для " + children;
                }
                return;
            }
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(4);
                if (name == null) {
                    continue;
                }
                ts.objectsSeen++;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanTree(ctx, treeUri, id, depth + 1, ts);
                } else if (name.endsWith(EXT)) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                    ts.files.add(new BackupInfo(docUri, null, name,
                            Math.max(0, c.getLong(2)), c.getLong(3)));
                } else if (ts.sampleNames.size() < 5) {
                    ts.sampleNames.add(name);
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }
}
