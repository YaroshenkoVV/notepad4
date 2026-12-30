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

        btnCreate.setOnClickListener(v -> withStorage(() -> doCreate(false)));
        btnRestore.setOnClickListener(v -> withStorage(this::showBackupList));

        treeLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(), uri -> {
                    if (uri == null) {
                        return;
                    }
                    try {
                        getContentResolver().takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Exception ignored) {
                        // провайдер не дал постоянный доступ — сгодится и разовый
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
    }

    // ===== список копий: MediaStore + SAF-дерево =====

    /** Сохранённый SAF-Uri папки с копиями (если доступ ещё действует). */
    private Uri savedTreeUri() {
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
        // доступ отозван — забываем
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit().remove("backup_tree_uri").apply();
        return null;
    }

    /**
     * Объединённый список: MediaStore (быстрый путь) + SAF-дерево (работает,
     * даже когда индекс пуст — например, после переустановки приложения).
     */
    private List<BackupManager.BackupInfo> listAll() {
        Map<String, BackupManager.BackupInfo> merged = new LinkedHashMap<>();
        Uri tree = savedTreeUri();
        if (tree != null) {
            try {
                for (BackupManager.BackupInfo b : BackupManager.listViaTree(this, tree)) {
                    merged.put(b.name, b);
                }
            } catch (Exception ignored) {
                // дерево недоступно — остаётся MediaStore
            }
        }
        try {
            for (BackupManager.BackupInfo b : BackupManager.list(this)) {
                merged.putIfAbsent(b.name, b);
            }
        } catch (Exception ignored) {
            // MediaStore может быть пуст/недоступен — это не фатально
        }
        List<BackupManager.BackupInfo> out = new ArrayList<>(merged.values());
        out.sort((a, b) -> Long.compare(b.dateMs, a.dateMs));
        return out;
    }

    /** Диалог «папка не найдена в индексе» → выбор папки через SAF. */
    private void offerFolderPicker(boolean afterRestoreFlow) {
        pendingAfterTree = afterRestoreFlow;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_none_found)
                .setMessage(R.string.backup_folder_missing_hint)
                .setPositiveButton(R.string.backup_pick_folder, (d, w) ->
                        treeLauncher.launch(Uri.parse(
                                "content://com.android.externalstorage.documents/tree/primary%3ADocuments")))
                .setNegativeButton(R.string.alert_dialog_cancel, (d, w) ->
                        pendingAfterTree = false)
                .show();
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
            statsView.setText(getString(R.string.backup_stats_fmt, list.size(), date)
                    + "\n" + getString(R.string.backup_stats_size, kb, mb));
        } catch (Exception e) {
            statsView.setText(getString(R.string.backup_fail) + e.getMessage());
        }
    }

    // ===== создание копии =====

    private void doCreate(boolean auto) {
        try {
            BackupManager.create(this, auto);
            if (!auto) {
                toast(R.string.backup_created);
            }
            // MediaStore может не успеть синхронизировать размер — повторяем через 100 мс
            statsView.postDelayed(this::refreshStats, 100);
        } catch (Exception e) {
            toast(getString(R.string.backup_fail) + e.getMessage());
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
        try {
            // если база не пуста — сначала страховочная копия «..._auto.bkpnt4»
            if (countNotes() > 0) {
                try {
                    BackupManager.create(this, true);
                } catch (Exception e) {
                    toast(R.string.backup_auto_failed);
                    return;
                }
            }
            android.net.Uri source = backup.uri != null ? backup.uri
                    : android.net.Uri.fromFile(backup.file);
            DbRestore.restoreTo(this, source);
            PreferenceManager.getDefaultSharedPreferences(this)
                    .edit().putBoolean("db_replaced", true).apply();
            toast(R.string.backup_restored);
            finish();
        } catch (Exception e) {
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
