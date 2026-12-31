package com.android.demo.notepad4;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Экран «Управление бекапами» (beta3): создание копий в «Документы/notes4»,
 * восстановление из копии и статистика (число копий, дата свежайшей, объём).
 *
 * Перед восстановлением, если база не пуста, создаётся страховочная копия
 * с суффиксом «_auto». После восстановления Notepadv3 перезапускает открытие базы
 * по флагу «db_replaced» в SharedPreferences.
 */
public class BackupManagerActivity extends AppCompatActivity {

    private View root;
    private View content;
    private android.widget.TextView statsView;
    private MaterialButton btnCreate;
    private MaterialButton btnRestore;

    private ActivityResultLauncher<String[]> permLauncher;
    private Runnable pendingAction;

    /** Выбор папки с копиями через SAF (когда MediaStore-индекс пуст). */
    private ActivityResultLauncher<Uri> treeLauncher;
    private boolean pendingAfterTree;

    /** Папка, выбранная в этой сессии (даже если persistable-доступ не выдался). */
    private Uri sessionTreeUri;
    /** Выбор файла копии напрямую (крайний случай — когда папка не работает). */
    private ActivityResultLauncher<String[]> fileLauncher;
    /** Последняя ошибка обхода источников — для диагностики. */
    private String lastListError;
    // диагностика последнего listAll():
    private int diagTreeObjects;          // сколько объектов вернул SAF-провайдер
    private int diagTreeMatched;          // из них *.bkpnt4
    private java.util.List<String> diagTreeSamples = new ArrayList<>();
    private String diagTreeError;
    private int diagMsCount;              // строк из MediaStore

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_backup_manager);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        root = findViewById(R.id.root);
        content = findViewById(R.id.content);
        statsView = findViewById(R.id.stats);
        btnCreate = findViewById(R.id.btn_create);
        btnRestore = findViewById(R.id.btn_restore);

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            float density = getResources().getDisplayMetrics().density;
            ((AppBarLayout) findViewById(R.id.appbar)).setPadding(0, bars.top, 0, 0);
            CoordinatorLayout.LayoutParams fabLp = null; // fab нет, только контент
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                    content.getPaddingRight(), bars.bottom + (int) (16 * density));
            return WindowInsetsCompat.CONSUMED;
        });

        permLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), res -> {
                    if (pendingAction != null) {
                        Boolean ok = res.get(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                        if (!BackupManager.isLegacy() || Boolean.TRUE.equals(ok)) {
                            pendingAction.run();
                        } else {
                            toast(R.string.backup_no_permission);
                        }
                    }
                    pendingAction = null;
                });

        btnCreate = findViewById(R.id.btn_create);
        btnRestore = findViewById(R.id.btn_restore);
        btnCreate.setOnClickListener(v -> withStorage(() -> doCreate(false)));
        btnRestore.setOnClickListener(v -> withStorage(this::showBackupList));
        findViewById(R.id.btn_refresh).setOnClickListener(v -> refreshList());
        findViewById(R.id.btn_restore_file).setOnClickListener(v ->
                fileLauncher.launch(new String[]{"*/*"}));
        findViewById(R.id.btn_reset_logs).setOnClickListener(v -> exportLogs());

        treeLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(), uri -> {
                    if (uri == null) {
                        pendingAfterTree = false;
                        return;
                    }
                    sessionTreeUri = uri;
                    BackupLog.log(this, "tree selected: " + uri);
                    try {
                        getContentResolver().takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        BackupLog.log(this, "tree persistable permission: OK");
                    } catch (Exception e) {
                        // постоянный доступ не выдан — сгодится разовый (до конца процесса)
                        BackupLog.log(this, "tree persistable permission FAILED: " + e);
                        toast(getString(R.string.backup_persist_fail) + e.getMessage());
                    }
                    PreferenceManager.getDefaultSharedPreferences(this)
                            .edit().putString("backup_tree_uri", uri.toString()).apply();
                    if (pendingAfterTree) {
                        pendingAfterTree = false;
                        showBackupList();
                    } else {
                        refreshStats();
                    }
                });

        // крахмальный путь: выбрать конкретный файл копии напрямую
        fileLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), uri -> {
                    if (uri == null) {
                        return;
                    }
                    String name = "backup";
                    try {
                        android.database.Cursor c = getContentResolver().query(uri,
                                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                                null, null, null);
                        if (c != null) {
                            if (c.moveToFirst()) {
                                name = c.getString(0);
                            }
                            c.close();
                        }
                    } catch (Exception ignored) {
                    }
                    BackupLog.log(this, "file picked: " + name + " uri=" + uri);
                    confirmRestore(new BackupManager.BackupInfo(uri, null,
                            name == null ? "backup" : name, 0, System.currentTimeMillis()));
                });
    }

    // ===== список копий: MediaStore + SAF-дерево =====

    /** Сохранённый SAF-Uri папки с копиями (если доступ ещё действует). */
    private Uri savedTreeUri() {
        // папка, выбранная в этой сессии, действует всегда (разовый grant)
        if (sessionTreeUri != null) {
            return sessionTreeUri;
        }
        String s = PreferenceManager.getDefaultSharedPreferences(this)
                .getString("backup_tree_uri", null);
        if (s == null) {
            return null;
        }
        Uri uri = Uri.parse(s);
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            if (p.isReadPermission() && uri.equals(p.getUri())) {
                return uri;
            }
        }
        // постоянный доступ отозван — но самUri не удаляем: вдруг снова станет доступен
        return null;
    }

    /**
     * Объединённый список: MediaStore (быстрый путь) + SAF-дерево (работает,
     * даже когда индекс пуст — например, после переустановки приложения).
     */
    private List<BackupManager.BackupInfo> listAll() {
        Map<String, BackupManager.BackupInfo> merged = new LinkedHashMap<>();
        StringBuilder errors = new StringBuilder();
        diagTreeObjects = 0;
        diagTreeMatched = 0;
        diagTreeSamples = new ArrayList<>();
        diagTreeError = null;
        diagMsCount = 0;
        Uri tree = savedTreeUri();
        if (tree != null) {
            BackupManager.TreeScan ts = BackupManager.scanTreeDetailed(this, tree);
            for (BackupManager.BackupInfo b : ts.files) {
                merged.put(b.name, b);
            }
            diagTreeObjects = ts.objectsSeen;
            diagTreeMatched = ts.files.size();
            diagTreeSamples = ts.sampleNames;
            diagTreeError = ts.error;
            if (ts.error != null) {
                errors.append("папка: ").append(ts.error).append("; ");
            }
        }
        try {
            List<BackupManager.BackupInfo> ms = BackupManager.list(this);
            diagMsCount = ms.size();
            for (BackupManager.BackupInfo b : ms) {
                merged.putIfAbsent(b.name, b);
            }
        } catch (Exception e) {
            errors.append("MediaStore: ").append(e.getClass().getSimpleName())
                    .append(" ").append(e.getMessage());
        }
        lastListError = errors.length() == 0 ? null : errors.toString();
        BackupLog.log(this, "listAll: tree=" + (tree != null ? tree : "-")
                + " treeObjects=" + diagTreeObjects + " treeMatched=" + diagTreeMatched
                + " treeError=" + diagTreeError
                + " samples=" + diagTreeSamples
                + " msRows=" + diagMsCount + " merged=" + merged.size()
                + (lastListError != null ? " error=" + lastListError : ""));
        List<BackupManager.BackupInfo> out = new ArrayList<>(merged.values());
        out.sort((a, b) -> Long.compare(b.dateMs, a.dateMs));
        return out;
    }

    /**
     * Копии не найдены: показать диагностику и дать два пути —
     * выбрать папку заново или выбрать конкретный файл копии.
     */
    private void offerFolderPicker(boolean afterRestoreFlow) {
        pendingAfterTree = afterRestoreFlow;
        String msg = getString(R.string.backup_folder_missing_hint);
        if (lastListError != null) {
            msg = msg + "\n\n" + getString(R.string.backup_diag_error, lastListError);
        } else if (savedTreeUri() != null) {
            msg = msg + "\n\n" + getString(R.string.backup_diag_empty_tree,
                    android.provider.DocumentsContract.getTreeDocumentId(savedTreeUri()));
        }
        final String finalMsg = msg;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_none_found)
                .setMessage(finalMsg)
                .setPositiveButton(R.string.backup_pick_folder, (d, w) ->
                        treeLauncher.launch(Uri.parse(
                                "content://com.android.externalstorage.documents/tree/primary%3ADocuments")))
                .setNeutralButton(R.string.backup_pick_file, (d, w) -> {
                    pendingAfterTree = false;
                    fileLauncher.launch(new String[]{"*/*"});
                })
                .setNegativeButton(R.string.alert_dialog_cancel, (d, w) ->
                        pendingAfterTree = false)
                .show();
    }

    /** Кнопка «Обновить список»: перечитать источники и показать результат. */
    private void refreshList() {
        List<BackupManager.BackupInfo> list = listAll();
        Uri tree = savedTreeUri();
        StringBuilder info = new StringBuilder();
        info.append(getString(R.string.backup_refresh_result, list.size()));
        if (tree != null) {
            info.append("; ").append(getString(R.string.backup_diag_tree_fmt,
                    android.provider.DocumentsContract.getTreeDocumentId(tree),
                    diagTreeObjects, diagTreeMatched));
            if (diagTreeObjects == 0 && !diagTreeSamples.isEmpty()) {
                info.append("; ").append(getString(R.string.backup_diag_samples,
                        String.join(", ", diagTreeSamples)));
            }
        }
        info.append("; ").append(getString(R.string.backup_diag_ms, diagMsCount));
        if (lastListError != null) {
            info.append("; ").append(getString(R.string.backup_diag_error, lastListError));
        }
        toast(info.toString());
        refreshStats();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStats();
    }

    // ===== разрешения (только старые API 24–28) =====

    private void withStorage(Runnable action) {
        if (!BackupManager.isLegacy() || ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            action.run();
            return;
        }
        pendingAction = action;
        permLauncher.launch(new String[]{
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE});
    }

    // ===== статистика =====

    private void refreshStats() {
        try {
            List<BackupManager.BackupInfo> list = listAll();
            if (list.isEmpty()) {
                statsView.setText(R.string.backup_stats_none);
                return;
            }
            long total = 0;
            for (BackupManager.BackupInfo b : list) {
                total += b.size;
            }
            String date = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
                    .format(new Date(list.get(0).dateMs));
            long kb = Math.round(total / 1024.0);
            String mb = String.format(Locale.getDefault(), "%.2f", total / (1024.0 * 1024.0));
            StringBuilder sb = new StringBuilder();
            sb.append(getString(R.string.backup_stats_fmt, list.size(), date))
                    .append("\n").append(getString(R.string.backup_stats_size, kb, mb));
            Uri tree = savedTreeUri();
            if (tree != null) {
                sb.append("\n").append(getString(R.string.backup_tree_connected,
                        android.provider.DocumentsContract.getTreeDocumentId(tree)));
            }
            statsView.setText(sb.toString());
        } catch (Exception e) {
            statsView.setText(getString(R.string.backup_fail) + e.getMessage());
        }
    }

    // ===== создание копии =====

    private void doCreate(boolean auto) {
        try {
            BackupManager.BackupInfo b = BackupManager.create(this, auto, savedTreeUri());
            BackupLog.log(this, "create OK: " + b.name + " size=" + b.size
                    + " auto=" + auto + " uri=" + (b.uri != null ? b.uri : "file"));
            if (!auto) {
                toast(R.string.backup_created);
            }
            // MediaStore может не успеть синхронизировать размер — повторяем через 100 мс
            statsView.postDelayed(this::refreshStats, 100);
        } catch (Exception e) {
            BackupLog.log(this, "create FAILED: " + e);
            toast(getString(R.string.backup_fail) + e.getMessage());
        }
    }

    /** «Сбросить логи»: выгрузка журнала в папку с бекапами (txt) и очистка. */
    private void exportLogs() {
        String name = "backup_log_"
                + new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US)
                        .format(new Date()) + ".txt";
        try {
            BackupLog.exportTo(this, name, savedTreeUri());
            BackupLog.log(this, "logs exported: " + name);
            BackupLog.clear(this);
            toast(getString(R.string.backup_logs_exported, name));
        } catch (Exception e) {
            BackupLog.log(this, "logs export FAILED: " + e);
            toast(e.getMessage() != null && e.getMessage().contains("журнал пуст")
                    ? getString(R.string.backup_logs_empty)
                    : getString(R.string.backup_logs_fail, String.valueOf(e)));
        }
    }

    // ===== восстановление =====

    private void showBackupList() {
        final List<BackupManager.BackupInfo> list = listAll();
        if (list.isEmpty()) {
            // индекс MediaStore пуст (такое бывает после переустановки приложения,
            // файлы при этом лежат в Documents/notes4) — предлагаем указать папку
            offerFolderPicker(true);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            BackupManager.BackupInfo b = list.get(i);
            names[i] = b.name + "  •  " + fmt.format(new Date(b.dateMs))
                    + "  •  " + Math.max(1, Math.round(b.size / 1024.0)) + " КБ";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_restore)
                .setItems(names, (d, which) -> confirmRestore(list.get(which)))
                .show();
    }

    private void confirmRestore(BackupManager.BackupInfo backup) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_restore_title)
                .setMessage(R.string.backup_restore_msg)
                .setPositiveButton(R.string.alert_dialog_ok, (d, w) -> doRestore(backup))
                .setNegativeButton(R.string.alert_dialog_cancel, null)
                .show();
    }

    private void doRestore(BackupManager.BackupInfo backup) {
        BackupLog.log(this, "restore start: " + backup.name);
        try {
            // если база не пуста — сначала страховочная копия «..._auto.bkpnt4»
            if (countNotes() > 0) {
                try {
                    BackupManager.create(this, true, savedTreeUri());
                    BackupLog.log(this, "auto-copy before restore: OK");
                } catch (Exception e) {
                    BackupLog.log(this, "auto-copy before restore FAILED: " + e);
                    toast(R.string.backup_auto_failed);
                    return;
                }
            }
            android.net.Uri source = backup.uri != null ? backup.uri
                    : android.net.Uri.fromFile(backup.file);
            DbRestore.restoreTo(this, source);
            PreferenceManager.getDefaultSharedPreferences(this)
                    .edit().putBoolean("db_replaced", true).apply();
            BackupLog.log(this, "restore OK: " + backup.name);
            toast(R.string.backup_restored);
            finish();
        } catch (Exception e) {
            BackupLog.log(this, "restore FAILED: " + e);
            toast(getString(R.string.backup_fail) + e.getMessage());
        }
    }

    private int countNotes() {
        NotesDb tdb = new NotesDb(this);
        try {
            tdb.open();
            return tdb.fetchAllNotes(null).getCount();
        } finally {
            tdb.close();
        }
    }

    private void toast(int resId) {
        toast(getString(resId));
    }

    private void toast(String text) {
        Snackbar.make(root, text, Snackbar.LENGTH_LONG).show();
    }
}
