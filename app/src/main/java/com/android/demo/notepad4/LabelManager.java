package com.android.demo.notepad4;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Порт LabelManager из com.android.demo.notepad3.
 * Пользовательские метки хранятся в SharedPreferences (ключ "labels", строка вида "метка1:метка2:"),
 * специальные метки — Active / All / Trash. Значения меток в заметках — в колонке labels как ":метка1:метка2:".
 */
public class LabelManager {

    public static final String ACTIVE_LABEL = "Active";
    public static final String LABEL_SEPARATOR = ":";

    private final Context context;
    private final NotesDb database;
    private final SharedPreferences pref;
    private final String specialLabels = "Active:All:Trash";
    private final String specialLabelNames;
    private String prefLabels;

    public LabelManager(Context context, SharedPreferences pref, NotesDb db) {
        this.context = context;
        this.database = db;
        this.pref = pref;
        this.prefLabels = pref.getString("labels", "");
        this.specialLabelNames = context.getString(R.string.label_active) + ":"
                + context.getString(R.string.label_all) + ":"
                + context.getString(R.string.label_trash);
    }

    public String[] labels() {
        return ("Active:" + prefLabels).split(":");
    }

    public String[] checkableLabelNames() {
        return (context.getString(R.string.label_active) + ":" + prefLabels).split(":");
    }

    public void update(List<String> newLabels) {
        String newPref = "";
        for (String label : newLabels) {
            if (specialLabels.indexOf(label) == -1) {
                newPref = newPref + label + ":";
            }
        }
        this.prefLabels = newPref;
        store();
    }

    public void update() {
        String newPrefLabels = pref.getString("labels", "");
        if (!newPrefLabels.equals(prefLabels)) {
            String[] newLabels = newPrefLabels.split(":");
            for (String newLabel : newLabels) {
                if (!newLabel.isEmpty() && prefLabels.indexOf(newLabel + ":") < 0) {
                    removeLabelFromDB(newLabel);
                }
            }
            this.prefLabels = newPrefLabels;
        }
    }

    public String[] allLabels() {
        return (specialLabels + ":" + prefLabels).split(":");
    }

    public String[] allLabelNames() {
        return (specialLabelNames + ":" + prefLabels).split(":");
    }

    public String labelName(String label) {
        if (ACTIVE_LABEL.equals(label)) {
            return context.getString(R.string.label_active);
        }
        if ("All".equals(label)) {
            return context.getString(R.string.label_all);
        }
        if ("Trash".equals(label)) {
            return context.getString(R.string.label_trash);
        }
        return label;
    }

    public String[] userDefinedLabels() {
        return prefLabels.split(":");
    }

    private void store() {
        pref.edit().putString("labels", prefLabels).apply();
    }

    public void addLabel(String label) {
        if (label != null && !label.isEmpty() && prefLabels.indexOf(label + ":") == -1) {
            prefLabels += label + ":";
            store();
        }
    }

    public void removeLabelFromDB(String label) {
        Cursor cursor = database.fetchNotes(new String[]{"_id", "labels"});
        if (cursor.moveToFirst()) {
            do {
                long rowId = cursor.getLong(cursor.getColumnIndex("_id"));
                String labels = cursor.getString(cursor.getColumnIndex("labels"));
                if (labels != null) {
                    database.updateNoteLabels(rowId, labels.replaceAll(":" + label + ":", ":"));
                }
            } while (cursor.moveToNext());
        }
        cursor.close();
    }

    public void removeLabel(String label) {
        prefLabels = prefLabels.replaceAll(Pattern.quote(label) + ":", "");
        store();
        if (database != null) {
            removeLabelFromDB(label);
        }
    }

    public String labelOf(int index) {
        return allLabels()[index];
    }

    public String checkableLabelOf(int index) {
        return labels()[index];
    }

    public int indexOf(String label) {
        String[] labelArray = allLabels();
        for (int i = 0; i < labelArray.length; i++) {
            if (labelArray[i].equals(label)) {
                return i;
            }
        }
        return 0;
    }

    // ===== Разделы (beta1) =====

    /** Пользовательские разделы в сохранённом порядке. */
    public List<String> userSectionList() {
        List<String> out = new ArrayList<>();
        for (String l : prefLabels.split(":")) {
            if (!l.isEmpty()) {
                out.add(l);
            }
        }
        return out;
    }

    /** Сколько заметок содержат данный раздел. */
    public int countNotesIn(String label) {
        Cursor c = database.fetchNotes(label, null);
        int n = c.getCount();
        c.close();
        return n;
    }

    /**
     * Переименование раздела: токен меняется и в SharedPreferences (порядок сохраняется),
     * и в колонке labels всех затронутых заметок.
     */
    public void renameLabel(String oldName, String newName) {
        if (oldName == null || oldName.isEmpty() || newName == null || newName.isEmpty()
                || oldName.equals(newName)) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : userSectionList()) {
            sb.append(oldName.equals(l) ? newName : l).append(":");
        }
        prefLabels = sb.toString();
        store();

        Cursor c = database.fetchNotes(new String[]{"_id", "labels"});
        if (c.moveToFirst()) {
            do {
                long id = c.getLong(0);
                String labels = c.getString(1);
                if (labels != null && labels.contains(":" + oldName + ":")) {
                    List<String> tokens = new ArrayList<>();
                    for (String t : labels.split(":")) {
                        if (!t.isEmpty()) {
                            tokens.add(oldName.equals(t) ? newName : t);
                        }
                    }
                    database.updateNoteLabels(id, ":" + String.join(":", tokens) + ":");
                }
            } while (c.moveToNext());
        }
        c.close();
    }

    /** Безвозвратное удаление всех заметок, содержащих раздел. */
    public void deleteNotesIn(String label) {
        Cursor c = database.fetchNotes(label, null);
        List<Long> ids = new ArrayList<>();
        if (c.moveToFirst()) {
            int col = c.getColumnIndex("_id");
            do {
                ids.add(c.getLong(col));
            } while (c.moveToNext());
        }
        c.close();
        for (long id : ids) {
            database.deleteNote(id);
        }
    }

    /** Перенос всех заметок раздела в «Активные» (токен заменяется на Active). */
    public void moveNotesToActive(String label) {
        Cursor c = database.fetchNotes(new String[]{"_id", "labels"});
        if (c.moveToFirst()) {
            do {
                long id = c.getLong(0);
                String labels = c.getString(1);
                if (labels == null || !labels.contains(":" + label + ":")) {
                    continue;
                }
                LinkedHashSet<String> tokens = new LinkedHashSet<>();
                for (String t : labels.split(":")) {
                    if (!t.isEmpty() && !t.equals(label)) {
                        tokens.add(t);
                    }
                }
                tokens.add(ACTIVE_LABEL);
                database.updateNoteLabels(id, ":" + String.join(":", tokens) + ":");
            } while (c.moveToNext());
        }
        c.close();
    }

    /**
     * Удаление раздела: токен убирается из prefs и из labels всех заметок.
     * Что делать с самими заметками — решает вызывающая сторона
     * (до этого вызова она вызывает deleteNotesIn или moveNotesToActive).
     */
    public void removeSection(String label) {
        if (label == null || label.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : userSectionList()) {
            if (!l.equals(label)) {
                sb.append(l).append(":");
            }
        }
        prefLabels = sb.toString();
        store();
        removeLabelFromDB(label);
    }
}
