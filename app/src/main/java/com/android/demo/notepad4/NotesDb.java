package com.android.demo.notepad4;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

/**
 * Порт NotesDb из com.android.demo.notepad3 — схема БД сохранена 1:1,
 * чтобы старые базы (в т.ч. бэкап пользователя) открывались без миграций.
 *
 * Файл БД: databases/data (DATABASE_NAME = "data"), версия 6.
 *
 * Отличия от оригинала (осознанные):
 *   - параметризованные SQL-запросы (selectionArgs) вместо конкатенации;
 *   - курсоры закрываются аккуратно (в оригинале утекали);
 *   - убран отладочный Log.i("#####@@@@@"...);
 *   - WidgetController/Reminder пока заглушки (реальные — фазы виджета и напоминаний).
 */
public class NotesDb {

    private static final String TAG = "NotesDb";

    private static final String DATABASE_CREATE =
            "create table notes (_id integer primary key autoincrement, "
            + "title text not null, body text not null, mode integer, "
            + "pictures text, reminder text, date text, labels text);";
    public static final String DATABASE_NAME = "data";
    private static final String DATABASE_TABLE = "notes";
    private static final int DATABASE_VERSION = 6;

    public static final String KEY_ROWID = "_id";
    public static final String KEY_TITLE = "title";
    public static final String KEY_BODY = "body";
    public static final String KEY_MODE = "mode";
    public static final String KEY_PICS = "pictures";
    public static final String KEY_REMINDER = "reminder";
    public static final String KEY_DATE = "date";
    public static final String KEY_LABELS = "labels";

    private static final String[] LIST_COLUMNS =
            {KEY_ROWID, KEY_TITLE, KEY_BODY, KEY_MODE, KEY_DATE, KEY_LABELS};
    private static final String ID_WHERE = "_id = ?";

    private final Context mCtx;
    private SQLiteDatabase mDb;
    private DatabaseHelper mDbHelper;

    private static class DatabaseHelper extends SQLiteOpenHelper {
        DatabaseHelper(Context context) {
            super(context, DATABASE_NAME, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL(DATABASE_CREATE);
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            Log.w(TAG, "Upgrading database from version " + oldVersion + " to " + newVersion + ".");
            if (oldVersion <= 2 && newVersion > 2) {
                addColumnIfMissing(db, "pictures", "text");
            }
            if (oldVersion <= 3 && newVersion > 3) {
                addColumnIfMissing(db, "reminder", "text");
            }
            if (oldVersion <= 4 && newVersion > 4) {
                addColumnIfMissing(db, "date", "text");
            }
            if (oldVersion <= 5 && newVersion > 5) {
                addColumnIfMissing(db, "labels", "text");
                db.execSQL("UPDATE notes SET labels=':Active:'");
            }
        }

        private void addColumnIfMissing(SQLiteDatabase db, String column, String type) {
            try {
                db.execSQL("ALTER TABLE notes ADD COLUMN " + column + " " + type);
            } catch (SQLiteException e) {
                String msg = e.getMessage();
                if (msg == null || msg.indexOf("duplicate column") < 0) {
                    throw e;
                }
            }
        }
    }

    public NotesDb(Context ctx) {
        this.mCtx = ctx;
    }

    public NotesDb open() throws SQLException {
        this.mDbHelper = new DatabaseHelper(mCtx);
        this.mDb = mDbHelper.getWritableDatabase();
        return this;
    }

    public void close() {
        if (mDb != null) {
            mDb.close();
        }
        if (mDbHelper != null) {
            mDbHelper.close();
        }
    }

    public long createNote(String title, String body, int mode, String pics,
                           String reminder, String date, String label) {
        ContentValues initialValues = new ContentValues();
        initialValues.put(KEY_TITLE, title);
        initialValues.put(KEY_BODY, body);
        initialValues.put(KEY_MODE, mode);
        initialValues.put(KEY_PICS, pics);
        initialValues.put(KEY_REMINDER, reminder);
        initialValues.put(KEY_DATE, date);
        initialValues.put(KEY_LABELS, ":" + label + ":");
        return mDb.insert(DATABASE_TABLE, null, initialValues);
    }

    public boolean deleteNote(long rowId) {
        WidgetController.unpin(mCtx, rowId);
        return mDb.delete(DATABASE_TABLE, ID_WHERE, idArgs(rowId)) > 0;
    }

    public boolean deleteNote(long rowId, String label) {
        WidgetController.unpin(mCtx, rowId);
        Cursor note = mDb.query(DATABASE_TABLE,
                new String[]{KEY_TITLE, KEY_REMINDER},
                ID_WHERE, idArgs(rowId), null, null, null, null);
        String reminderDate = null;
        String title = null;
        if (note != null) {
            if (note.moveToFirst()) {
                reminderDate = note.getString(note.getColumnIndexOrThrow(KEY_REMINDER));
                title = note.getString(note.getColumnIndexOrThrow(KEY_TITLE));
            }
            note.close();
        }
        if (reminderDate != null) {
            updateNoteReminder(rowId, null);
            PendingIntent alertIntent = Reminder.alertIntent(mCtx, rowId, title);
            AlarmManager am = (AlarmManager) mCtx.getSystemService(Context.ALARM_SERVICE);
            if (am != null && alertIntent != null) {
                am.cancel(alertIntent);
            }
        }
        if ("Trash".equals(label)) {
            return deleteNote(rowId);
        }
        updateNoteLabels(rowId, ":Trash:");
        return true;
    }

    public Cursor fetchAllNotes(String orderBy) {
        return mDb.query(DATABASE_TABLE, LIST_COLUMNS, null, null, null, null, orderBy);
    }

    public Cursor fetchNotesWithReminder() {
        return mDb.query(DATABASE_TABLE,
                new String[]{KEY_ROWID, KEY_TITLE, KEY_BODY, KEY_MODE, KEY_DATE, KEY_REMINDER, KEY_LABELS},
                "reminder is not null and labels NOT LIKE '%:Trash:%'",
                null, null, null, null);
    }

    public Cursor fetchNotes(String label, String orderBy) {
        if ("All".equals(label)) {
            return mDb.query(DATABASE_TABLE, LIST_COLUMNS,
                    "labels NOT LIKE '%:Trash:%'", null, null, null, orderBy);
        }
        return mDb.query(DATABASE_TABLE, LIST_COLUMNS,
                "labels LIKE ?", new String[]{"%:" + label + ":%"}, null, null, orderBy);
    }

    public Cursor fetchNotesBySearch(String query) {
        String like = "%" + query + "%";
        Cursor cursor = mDb.query(true, DATABASE_TABLE, LIST_COLUMNS,
                "title LIKE ? OR body LIKE ?",
                new String[]{like, like}, null, null, null, null);
        if (cursor != null) {
            cursor.moveToFirst();
        }
        return cursor;
    }

    public Cursor fetchNote(long rowId) throws SQLException {
        Cursor mCursor = mDb.query(true, DATABASE_TABLE,
                new String[]{KEY_ROWID, KEY_TITLE, KEY_BODY, KEY_MODE, KEY_PICS,
                        KEY_REMINDER, KEY_DATE, KEY_LABELS},
                ID_WHERE, idArgs(rowId), null, null, null, null);
        if (mCursor != null) {
            mCursor.moveToFirst();
        }
        return mCursor;
    }

    public Cursor fetchNotes(String[] columns) {
        return mDb.query(DATABASE_TABLE, columns, null, null, null, null, null);
    }

    public Cursor fetchNotes(String label, String orderBy, String[] columns) {
        return mDb.query(DATABASE_TABLE, columns,
                "labels LIKE ?", new String[]{"%:" + label + ":%"}, null, null, orderBy);
    }

    public boolean updateNote(long rowId, String title, String body, int mode,
                              String pics, String reminder) {
        ContentValues args = new ContentValues();
        args.put(KEY_TITLE, title);
        args.put(KEY_BODY, body);
        args.put(KEY_MODE, mode);
        args.put(KEY_PICS, pics);
        args.put(KEY_REMINDER, reminder);
        return mDb.update(DATABASE_TABLE, args, ID_WHERE, idArgs(rowId)) > 0;
    }

    public boolean updateNote(long rowId, int mode, String pics, String reminder) {
        ContentValues args = new ContentValues();
        args.put(KEY_MODE, mode);
        args.put(KEY_PICS, pics);
        args.put(KEY_REMINDER, reminder);
        return mDb.update(DATABASE_TABLE, args, ID_WHERE, idArgs(rowId)) > 0;
    }

    public boolean updateNoteReminder(long rowId, String reminder) {
        ContentValues args = new ContentValues();
        args.put(KEY_REMINDER, reminder);
        return mDb.update(DATABASE_TABLE, args, ID_WHERE, idArgs(rowId)) > 0;
    }

    public boolean updateNoteLabels(long rowId, String labels) {
        ContentValues args = new ContentValues();
        args.put(KEY_LABELS, labels);
        return mDb.update(DATABASE_TABLE, args, ID_WHERE, idArgs(rowId)) > 0;
    }

    private static String[] idArgs(long rowId) {
        return new String[]{String.valueOf(rowId)};
    }
}
