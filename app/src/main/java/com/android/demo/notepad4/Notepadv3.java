package com.android.demo.notepad4;

import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import androidx.core.graphics.Insets;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Порт Notepadv3 — экран списка заметок, переработанный под Material 3.
 *
 * Изменения к оригинальному ListActivity:
 *  - чипы меток под тулбаром вместо диалога выбора;
 *  - корректная обработка window insets (edge-to-edge на Android 15: тулбар не под
 *    статус-баром, FAB над навигационной панелью);
 *  - MaterialAlertDialog/Snackbar вместо старых диалогов и тостов;
 *  - управление бекапами вынесено на отдельный экран (BackupManagerActivity).
 *
 * Логика БД, меток и сортировки сохранена 1:1 с оригиналом.
 */
public class Notepadv3 extends AppCompatActivity {

    public static final String KEY_LABEL = "label";

    static final String[] byOrderCommands = {"_id ASC", "_id DESC", "title ASC", "title DESC"};
    private static final List<String> SPECIAL_LABELS = Arrays.asList("Active", "All", "Trash");

    private NotesDb mDb;
    private LabelManager labelManager;
    private SharedPreferences prefs;
    private String label;
    private String searchQuery;

    private View root;
    private AppBarLayout appBar;
    private RecyclerView list;
    private ChipGroup chipGroup;
    private View emptyState;
    private TextView emptyText;
    private FloatingActionButton fab;
    private NotesAdapter adapter;

    private ActivityResultLauncher<Intent> noteLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notes);

        root = findViewById(R.id.root);
        appBar = findViewById(R.id.appbar);
        list = findViewById(R.id.notes_list);
        chipGroup = findViewById(R.id.chip_group);
        emptyState = findViewById(R.id.empty_state);
        emptyText = findViewById(R.id.empty_text);
        fab = findViewById(R.id.fab_add);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (savedInstanceState != null) {
            label = savedInstanceState.getString(KEY_LABEL);
        }
        if (label == null) {
            label = getIntent().getStringExtra("labels");
        }
        if (label == null) {
            label = LabelManager.ACTIVE_LABEL;
        }

        mDb = new NotesDb(this);
        mDb.open();
        labelManager = new LabelManager(this, prefs, mDb);

        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new NotesAdapter(new NotesAdapter.OnNoteInteraction() {
            @Override
            public void onNoteClick(long id) {
                openNote(id);
            }

            @Override
            public void onNoteLongClick(long id) {
                showNoteActions(id);
            }
        }, prefs);
        list.setAdapter(adapter);

        fab.setOnClickListener(v -> createNote());

        // edge-to-edge: контент не прячется под системными панелями
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            float density = getResources().getDisplayMetrics().density;
            appBar.setPadding(0, bars.top, 0, 0);
            CoordinatorLayout.LayoutParams fabLp =
                    (CoordinatorLayout.LayoutParams) fab.getLayoutParams();
            int base = (int) (16 * density);
            fabLp.setMargins(fabLp.leftMargin, fabLp.topMargin, fabLp.rightMargin,
                    bars.bottom + base);
            fab.setLayoutParams(fabLp);
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                    list.getPaddingRight(), bars.bottom + (int) (96 * density));
            return WindowInsetsCompat.CONSUMED;
        });

        noteLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), res -> refresh());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // на экране «Управление бекапами» базу могли подменить — перечитываем
        if (prefs.getBoolean("db_replaced", false)) {
            prefs.edit().putBoolean("db_replaced", false).apply();
            try {
                mDb.close();
            } catch (Exception ignored) {
                // уже закрыта — не страшно
            }
            mDb.open();
        }
        // разделы могли добавиться/переименоваться на странице «Управление разделами» —
        // LabelManager читает prefs при создании, пересоздаём его с актуальным списком
        labelManager = new LabelManager(this, prefs, mDb);
        refresh();
    }

    @Override
    protected void onDestroy() {
        if (mDb != null) {
            mDb.close();
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_LABEL, label);
    }

    private int currentOrderId() {
        try {
            return Integer.parseInt(prefs.getString("notes_order", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void refresh() {
        if (mDb == null) {
            return;
        }
        int orderId = currentOrderId();
        if (orderId < 0 || orderId >= byOrderCommands.length) {
            orderId = 0;
        }
        // раздел мог быть переименован/удалён на странице «Разделы» — откат на «Активные»
        if (!isLabelValid(label)) {
            label = LabelManager.ACTIVE_LABEL;
        }
        boolean searching = searchQuery != null && !searchQuery.isEmpty();
        Cursor c = searching
                ? mDb.fetchNotesBySearch(searchQuery)
                : mDb.fetchNotes(label, byOrderCommands[orderId]);

        List<NotesAdapter.NoteItem> items = new ArrayList<>();
        if (c != null) {
            if (c.moveToFirst()) {
                do {
                    NotesAdapter.NoteItem it = new NotesAdapter.NoteItem();
                    it.id = c.getLong(0);
                    it.title = c.getString(1);
                    it.body = c.getString(2);
                    it.mode = c.getInt(3);
                    it.date = c.getString(4);
                    items.add(it);
                } while (c.moveToNext());
            }
            c.close();
        }
        adapter.reloadOptions();
        adapter.setItems(items);

        emptyState.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        if (items.isEmpty()) {
            int resId;
            if (searching) {
                resId = R.string.empty_search;
            } else if ("Trash".equals(label)) {
                resId = R.string.empty_trash_new;
            } else {
                resId = R.string.empty_notes;
            }
            emptyText.setText(resId);
        }

        if (searching) {
            setTitle(getString(R.string.menu_search) + ": " + searchQuery);
        } else {
            setTitle(labelManager.labelName(label));
        }
        fab.setVisibility("Trash".equals(label) ? View.GONE : View.VISIBLE);
        rebuildChips();
    }

    // ===== чипы меток =====

    private void rebuildChips() {
        Set<String> all = new LinkedHashSet<>();
        for (String l : labelManager.allLabels()) {
            if (!l.isEmpty()) {
                all.add(l);
            }
        }
        all.addAll(distinctLabelsFromDb());
        chipGroup.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();
        for (String l : all) {
            Chip chip = (Chip) inflater.inflate(R.layout.chip_label, chipGroup, false);
            chip.setText(labelManager.labelName(l));
            chip.setChecked(l.equals(label));
            final String target = l;
            chip.setOnClickListener(v -> switchLabel(target));
            chipGroup.addView(chip);
        }
    }

    private boolean isLabelValid(String l) {
        if (SPECIAL_LABELS.contains(l)) {
            return true;
        }
        for (String x : labelManager.allLabels()) {
            if (x.equals(l)) {
                return true;
            }
        }
        return distinctLabelsFromDb().contains(l);
    }

    private void switchLabel(String newLabel) {
        if (newLabel == null || newLabel.equals(label)) {
            return;
        }
        label = newLabel;
        searchQuery = null;
        if (!SPECIAL_LABELS.contains(label)) {
            labelManager.addLabel(label);
        }
        refresh();
    }

    private Set<String> distinctLabelsFromDb() {
        Set<String> out = new LinkedHashSet<>();
        Cursor c = mDb.fetchNotes(new String[]{"labels"});
        if (c.moveToFirst()) {
            do {
                String s = c.getString(0);
                if (s != null) {
                    for (String p : s.split(":")) {
                        if (!p.isEmpty()) {
                            out.add(p);
                        }
                    }
                }
            } while (c.moveToNext());
        }
        c.close();
        return out;
    }

    // ===== действия со списком =====

    private void openNote(long id) {
        Intent i = new Intent(this, NoteEdit.class);
        i.putExtra("_id", id);
        i.putExtra("labels", label);
        noteLauncher.launch(i);
    }

    private void createNote() {
        Intent i = new Intent(this, NoteEdit.class);
        i.putExtra("labels", label);
        i.putExtra(NoteEdit.KEY_EDIT, true);
        noteLauncher.launch(i);
    }

    private void showNoteActions(long id) {
        boolean inTrash = "Trash".equals(label);
        String[] options = inTrash
                ? new String[]{getString(R.string.restore), getString(R.string.menu_delete)}
                : new String[]{getString(R.string.archive)};
        new MaterialAlertDialogBuilder(this)
                .setItems(options, (d, which) -> {
                    if (inTrash) {
                        if (which == 0) {
                            mDb.updateNoteLabels(id, ":Active:");
                        } else {
                            mDb.deleteNote(id, "Trash");
                        }
                    } else {
                        mDb.deleteNote(id, label);
                    }
                    refresh();
                })
                .show();
    }

    // ===== меню =====

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_notes, menu);
        SearchView searchView = (SearchView) menu.findItem(R.id.search).getActionView();
        if (searchView != null) {
            if (searchQuery != null) {
                searchView.setQuery(searchQuery, false);
            }
            searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                @Override
                public boolean onQueryTextSubmit(String query) {
                    applySearch(query);
                    return true;
                }

                @Override
                public boolean onQueryTextChange(String newText) {
                    applySearch(newText);
                    return true;
                }
            });
        }
        return true;
    }

    private void applySearch(String query) {
        searchQuery = (query == null || query.isEmpty()) ? null : query;
        refresh();
    }


    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.sort) {
            showSortDialog();
            return true;
        }
        if (id == R.id.backup_manager) {
            startActivity(new Intent(this, BackupManagerActivity.class));
            return true;
        }
        if (id == R.id.sections) {
            startActivity(new Intent(this, SectionsActivity.class));
            return true;
        }
        if (id == R.id.settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void setOrder(int idx) {
        prefs.edit().putString("notes_order", String.valueOf(idx)).apply();
        refresh();
    }

    /**
     * Сортировка — диалог с radio-списком (вместо подменю: состояние галочки
     * в SubMenu на части устройств обновляется некорректно).
     * Отмеченный пункт берётся прямо из prefs — рассинхрон исключён.
     */
    private void showSortDialog() {
        String[] names = {
                getString(R.string.sort_date_asc),
                getString(R.string.sort_date_desc),
                getString(R.string.sort_name_asc),
                getString(R.string.sort_name_desc)
        };
        int cur = currentOrderId();
        if (cur < 0 || cur >= names.length) {
            cur = 0;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.menu_sort)
                .setSingleChoiceItems(names, cur, (d, which) -> {
                    setOrder(which);
                    d.dismiss();
                })
                .show();
    }

}
