package com.android.demo.notepad4;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Страница «Разделы» (beta1): добавление, переименование, удаление и
 * изменение порядка пользовательских разделов (меток).
 *
 * Порядок разделов — порядок токенов в SharedPreferences("labels");
 * перетаскивание — только за значок-ручку справа (ItemTouchHelper + getMovementFlags-gate).
 */
public class SectionsActivity extends AppCompatActivity {

    private NotesDb mDb;
    private LabelManager labelManager;
    private SectionsAdapter adapter;
    private View emptyState;
    private RecyclerView list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sections);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        list = findViewById(R.id.sections_list);
        emptyState = findViewById(R.id.empty_state);

        // edge-to-edge: контент не прячется под системными панелями
        View root = findViewById(R.id.root);
        final AppBarLayout appBar = findViewById(R.id.appbar);
        final FloatingActionButton fab = findViewById(R.id.fab_add_section);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            float density = getResources().getDisplayMetrics().density;
            appBar.setPadding(0, bars.top, 0, 0);
            CoordinatorLayout.LayoutParams fabLp =
                    (CoordinatorLayout.LayoutParams) fab.getLayoutParams();
            fabLp.setMargins(fabLp.leftMargin, fabLp.topMargin, fabLp.rightMargin,
                    bars.bottom + (int) (16 * density));
            fab.setLayoutParams(fabLp);
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                    list.getPaddingRight(), bars.bottom + (int) (96 * density));
            return WindowInsetsCompat.CONSUMED;
        });

        mDb = new NotesDb(this);
        mDb.open();
        labelManager = new LabelManager(this,
                PreferenceManager.getDefaultSharedPreferences(this), mDb);

        adapter = new SectionsAdapter(
                new java.util.ArrayList<>(labelManager.userSectionList()),
                this::showSectionActions);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        ItemTouchHelper.Callback callback = new ItemTouchHelper.Callback() {
            @Override
            public int getMovementFlags(@NonNull RecyclerView rv,
                    @NonNull RecyclerView.ViewHolder vh) {
                // перетаскивание разрешено только строке, тронутой за значок-ручку
                if (vh == adapter.dragCandidate) {
                    return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
                }
                return 0;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView rv,
                    @NonNull RecyclerView.ViewHolder src,
                    @NonNull RecyclerView.ViewHolder target) {
                adapter.move(src.getBindingAdapterPosition(),
                        target.getBindingAdapterPosition());
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
                // свайпы удалением не запрещены — только перетаскивание
            }

            @Override
            public void clearView(@NonNull RecyclerView rv,
                    @NonNull RecyclerView.ViewHolder vh) {
                super.clearView(rv, vh);
                adapter.dragCandidate = null;
                persistOrder();
            }
        };
        new ItemTouchHelper(callback).attachToRecyclerView(list);

        fab.setOnClickListener(v -> showAddDialog());

        reload();
    }

    @Override
    protected void onDestroy() {
        if (mDb != null) {
            mDb.close();
        }
        super.onDestroy();
    }

    private void reload() {
        adapter.reload(new java.util.ArrayList<>(labelManager.userSectionList()));
        emptyState.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void persistOrder() {
        labelManager.update(adapter.items());
    }

    // ===== диалог ввода названия (добавление/переименование) =====

    private void showNameDialog(int titleRes, String initial,
            @NonNull java.util.function.Consumer<String> onOk) {
        TextInputLayout inputLayout = new TextInputLayout(this);
        inputLayout.setHint(getString(R.string.section_name_hint));
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(initial);
        input.setSelection(initial.length());
        inputLayout.addView(input);

        FrameLayout container = new FrameLayout(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, (int) (8 * getResources().getDisplayMetrics().density),
                pad, 0);
        container.addView(inputLayout);

        new MaterialAlertDialogBuilder(this)
                .setTitle(titleRes)
                .setView(container)
                .setPositiveButton(R.string.alert_dialog_ok, (d, w) ->
                        onOk.accept(input.getText().toString()))
                .setNegativeButton(R.string.alert_dialog_cancel, null)
                .show();
    }

    private void showAddDialog() {
        showNameDialog(R.string.add_section, "", this::addSection);
    }

    private void addSection(String raw) {
        String name = raw.trim();
        if (name.isEmpty()) {
            toast(R.string.section_name_empty);
            return;
        }
        if (labelManager.userSectionList().contains(name)) {
            toast(R.string.section_exists);
            return;
        }
        labelManager.addLabel(name);
        reload();
        list.scrollToPosition(adapter.getItemCount() - 1);
    }

    // ===== действия по строке =====

    private void showSectionActions(int index) {
        if (index < 0 || index >= adapter.getItemCount()) {
            return;
        }
        final String name = adapter.items().get(index);
        new MaterialAlertDialogBuilder(this)
                .setTitle(name)
                .setItems(new String[]{
                        getString(R.string.section_rename),
                        getString(R.string.section_delete)
                }, (d, which) -> {
                    if (which == 0) {
                        showRenameDialog(name);
                    } else {
                        confirmDelete(name);
                    }
                })
                .show();
    }

    private void showRenameDialog(String oldName) {
        showNameDialog(R.string.section_rename, oldName, raw -> renameSection(oldName, raw));
    }

    private void renameSection(String oldName, String raw) {
        String name = raw.trim();
        if (name.isEmpty()) {
            toast(R.string.section_name_empty);
            return;
        }
        if (!name.equals(oldName) && labelManager.userSectionList().contains(name)) {
            toast(R.string.section_exists);
            return;
        }
        labelManager.renameLabel(oldName, name);
        reload();
    }

    /**
     * Удаление раздела: предупреждение; если в разделе остались заметки —
     * выбор «удалить заметки» или «перенести в Активные».
     */
    private void confirmDelete(final String name) {
        int count = labelManager.countNotesIn(name);
        if (count == 0) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.section_delete_title, name))
                    .setMessage(R.string.section_delete_confirm)
                    .setPositiveButton(R.string.section_delete, (d, w) -> {
                        labelManager.removeSection(name);
                        reload();
                    })
                    .setNegativeButton(R.string.alert_dialog_cancel, null)
                    .show();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.section_delete_title, name))
                    .setMessage(getString(R.string.section_delete_warn, count))
                    .setPositiveButton(R.string.section_delete_notes, (d, w) -> {
                        labelManager.deleteNotesIn(name);
                        labelManager.removeSection(name);
                        reload();
                    })
                    .setNeutralButton(R.string.section_move_active, (d, w) -> {
                        labelManager.moveNotesToActive(name);
                        labelManager.removeSection(name);
                        reload();
                    })
                    .setNegativeButton(R.string.alert_dialog_cancel, null)
                    .show();
        }
    }

    private void toast(int resId) {
        Snackbar.make(list, resId, Snackbar.LENGTH_SHORT).show();
    }
}
