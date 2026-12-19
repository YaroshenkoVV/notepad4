package com.android.demo.notepad4;

import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Rect;
import android.text.TextUtils;
import android.util.TypedValue;
import androidx.core.graphics.Insets;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.ViewCompat;
import androidx.preference.PreferenceManager;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.textfield.TextInputLayout;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Порт NoteEdit — редактор заметки.
 * Область MVP: заголовок/тело, шифрование-замок (окно парольной фразы), удаление.
 * Напоминания, картинки, todo-список, привязка к виджету, отправка — следующие фазы.
 *
 * Логика окна пароля — как в оригинале (NoteEdit$3):
 *  - разблокировка существующей зашифрованной заметки (тело disabled) — ОДИН ввод;
 *  - установка нового пароля на открытой заметке (тело enabled) — ДВА ввода с подтверждением.
 */
public class NoteEdit extends AppCompatActivity {

    public static final String DATE_FORMAT = "MM/dd/yyyy HH:mm";
    public static final String KEY_EDIT = "editing";

    public static final int MODE_CLEAR = 0;
    public static final int MODE_ENCRYPTED = 1;

    // НЕ static: пароль принадлежит конкретному экземпляру редактора и не
    // «перетекает» между заметками/активностями
    private final CryptoHelper crypto = new CryptoHelper(CryptoHelper.EncryptionMedium);

    private NotesDb mDb;
    private Long mRowId;
    private String label;
    private int mode = MODE_CLEAR;
    private String passphrase = null;
    private boolean showPassWin = false;

    private EditText mTitle;
    private EditText mBody;
    private EditText mPass;
    private TextInputLayout mPassLayout;
    private ImageView mTitleExpand;
    private boolean titleExpanded = true;
    private View mPassWin;
    private TextView statusView;
    private ScrollView scrollBody;
    private Toast toast;

    // сквозные поля (в MVP не редактируются, но сохраняются как есть)
    private String reminderDate;
    private String pictures;

    public static String getCurrentTime() {
        return new SimpleDateFormat(DATE_FORMAT, Locale.US).format(Calendar.getInstance().getTime());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_note_edit);

        // защита от скриншотов/записи экрана и эскиза в «Недавних»
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        mPassLayout = findViewById(R.id.pass_layout);
        mTitleExpand = findViewById(R.id.title_expand);
        mTitleExpand.setOnClickListener(v -> toggleTitleExpanded());

        // edge-to-edge: контент не прячется под системными панелями И клавиатурой
        View root = findViewById(R.id.root);
        final AppBarLayout appBar = findViewById(R.id.appbar);
        final View content = findViewById(R.id.content);
        scrollBody = findViewById(R.id.scroll_body);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            appBar.setPadding(0, bars.top, 0, 0);
            content.setPadding(0, 0, 0, Math.max(bars.bottom, ime.bottom));
            if (ime.bottom > 0) {
                ensureCaretVisible();
            }
            return WindowInsetsCompat.CONSUMED;
        });

        mDb = new NotesDb(this);
        mDb.open();

        mTitle = findViewById(R.id.title);
        mBody = findViewById(R.id.body);
        mPass = findViewById(R.id.passphrase);
        mPassWin = findViewById(R.id.passwin);
        statusView = findViewById(R.id.status_text);
        Button confirm = findViewById(R.id.confirm);
        confirm.setOnClickListener(v -> onPassphraseConfirm());

        // масштаб текста из настроек ("text_size": 0.8/1/1.1/1.2/1.5)
        SharedPreferences pp = PreferenceManager.getDefaultSharedPreferences(this);
        float scale = 1f;
        try {
            scale = Float.parseFloat(pp.getString("text_size", "1"));
            if (scale <= 0.3f || scale > 3f) {
                scale = 1f;
            }
        } catch (Exception ignored) {
        }
        mTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20 * scale);
        mBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16 * scale);

        if (savedInstanceState != null) {
            showPassWin = savedInstanceState.getBoolean("show pass", false);
            mode = savedInstanceState.getInt("mode", MODE_CLEAR);
            if (savedInstanceState.containsKey("_id")) {
                mRowId = savedInstanceState.getLong("_id");
            }
            // пароль НАМЕРЕННО не восстанавливаем из сохранённого состояния:
            // после убийства процесса пароль вводится заново
        }

        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            label = extras.getString("labels");
            if (mRowId == null && extras.containsKey("_id")) {
                mRowId = extras.getLong("_id");
            }
        }

        populateFields();
        if (showPassWin && mPassWin.getVisibility() != View.VISIBLE) {
            showPassWindow();
        }
        updateStatus();
    }

    @Override
    protected void onDestroy() {
        if (mDb != null) {
            mDb.close();
        }
        // не оставляем пароль в памяти после закрытия редактора
        crypto.setPassword(null);
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        saveState();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mRowId != null) {
            outState.putLong("_id", mRowId);
        }
        outState.putBoolean("show pass", showPassWin);
        // пароль в saved state НЕ сохраняем (см. onCreate)
        outState.putInt("mode", mode);
    }

    // ===== Загрузка =====

    private void populateFields() {
        String title = "";
        String body = "";
        if (mRowId != null && mRowId > 0) {
            Cursor c = mDb.fetchNote(mRowId);
            if (c != null && c.moveToFirst()) {
                title = c.getString(c.getColumnIndexOrThrow(NotesDb.KEY_TITLE));
                body = c.getString(c.getColumnIndexOrThrow(NotesDb.KEY_BODY));
                mode = c.getInt(c.getColumnIndexOrThrow(NotesDb.KEY_MODE));
                reminderDate = c.getString(c.getColumnIndexOrThrow(NotesDb.KEY_REMINDER));
                pictures = c.getString(c.getColumnIndexOrThrow(NotesDb.KEY_PICS));
                c.close();

                if (mode == MODE_ENCRYPTED) {
                    if (passphrase != null) {
                        try {
                            body = crypto.decrypt(body);
                        } catch (CryptoHelperException e) {
                            // пароль из сохранённого состояния не подошёл — спрашиваем заново
                            passphrase = null;
                            crypto.setPassword(null);
                            showPassWindow();
                            lockBody(true);
                        }
                    } else {
                        showPassWindow();
                        lockBody(true);
                    }
                }
            } else if (c != null) {
                c.close();
            }
        }
        if (title == null) {
            title = "";
        }
        if (body == null) {
            body = "";
        }
        mTitle.setText(title);
        mBody.setText(body);
        mTitle.setSelection(mTitle.getText().length());
        // стрелка у заголовка видна, только если он не помещается в одну строку
        mTitle.post(() -> {
            boolean multiLine = mTitle.getLineCount() > 1;
            mTitleExpand.setVisibility(multiLine ? View.VISIBLE : View.INVISIBLE);
            if (multiLine) {
                applyTitleExpandState();
            }
        });
        setTitle(title.isEmpty() ? getString(R.string.new_note) : title);
    }

    // ===== Парольное окно =====

    private void showPassWindow() {
        mPassWin.setVisibility(View.VISIBLE);
        showPassWin = true;
        mPass.setText("");
        mPass.requestFocus();
        showKeyboard(mPass);
    }

    private void hidePassWindow() {
        mPassWin.setVisibility(View.GONE);
        showPassWin = false;
        mPass.setText("");
        mPassLayout.setHint(null);
        hideKeyboard(mPass);
    }

    private void lockBody(boolean locked) {
        mTitle.setEnabled(!locked);
        mBody.setEnabled(!locked);
    }

    private void onPassphraseConfirm() {
        String text = mPass.getText().toString();
        if (mBody.isEnabled()) {
            // Установка нового пароля — ОДИН ввод (двойное подтверждение убрано по просьбе пользователя)
            if (text.isEmpty()) {
                return;
            }
            setPassphrase(text);
            hidePassWindow();
            // оригинал: если тело уже hex — пытается расшифровать (восстановление после поворота)
            String b = mBody.getText().toString().replaceAll("\\s", "");
            if (CryptoHelper.isHexString(b)) {
                try {
                    mBody.setText(crypto.decrypt(b));
                } catch (CryptoHelperException ignored) {
                }
            }
        } else {
            // Разблокировка существующей заметки: один ввод
            String raw = mBody.getText().toString().replaceAll("\\s", "");
            if (!CryptoHelper.isHexString(raw)) {
                toast(getString(R.string.wrong_key));
                mPass.setText("");
                mPass.requestFocus();
                return;
            }
            try {
                setPassphrase(text);
                String decrypted = crypto.decrypt(raw);
                mBody.setText(decrypted);
                mBody.setSelection(mBody.getText().length());
                lockBody(false);
                hidePassWindow();
            } catch (CryptoHelperException e) {
                // Безопасный сброс: пароль не подошёл — состояние не сохраняем, шифртекст не трогаем
                passphrase = null;
                crypto.setPassword(null);
                toast(getString(R.string.wrong_key));
                mPass.setText("");
                mPass.requestFocus();
            }
        }
        invalidateOptionsMenu();
        updateStatus();
    }

    private void setPassphrase(String pass) {
        if (mode == MODE_CLEAR) {
            mode = MODE_ENCRYPTED;
            updateStatus();
        }
        this.passphrase = pass;
        crypto.setPassword(pass);
    }

    private void clearPassphrase() {
        if (mode == MODE_ENCRYPTED) {
            mode = MODE_CLEAR;
            updateStatus();
        }
        this.passphrase = null;
        crypto.setPassword(null);
    }

    // ===== Сохранение =====

    private void saveState() {
        if (mode == MODE_ENCRYPTED && passphrase == null) {
            return; // заметка заблокирована, пароль не введён — НЕ трогаем шифртекст
        }
        String t = mTitle.getText().toString();
        String b = mBody.getText().toString();
        if (t.isEmpty() && b.isEmpty()) {
            return;
        }
        if (passphrase != null) {
            try {
                b = crypto.encrypt(b);
                mode = MODE_ENCRYPTED;
            } catch (CryptoHelperException e) {
                toast("Encrypt error: " + e.getMessage());
                return; // не сохраняем открытым текст вместо шифртекста
            }
        }
        String pics = pictures != null ? pictures : "";
        if (mRowId == null) {
            String targetLabel = (label == null || label.isEmpty() || "All".equals(label))
                    ? "Active" : label;
            long id = mDb.createNote(t, b, mode, pics, reminderDate, getCurrentTime(), targetLabel);
            if (id > 0) {
                mRowId = id;
            }
        } else {
            mDb.updateNote(mRowId, t, b, mode, pics, reminderDate);
        }
    }

    // ===== Меню =====

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_note, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.menu_lock).setVisible(mode == MODE_CLEAR && !showPassWin);
        menu.findItem(R.id.menu_remove_lock).setVisible(mode == MODE_ENCRYPTED && passphrase != null);
        menu.findItem(R.id.menu_delete).setVisible(mRowId != null);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
            return true;
        }
        if (id == R.id.menu_done) {
            saveState();
            finish();
            return true;
        }
        if (id == R.id.menu_lock) {
            showPassWindow();
            invalidateOptionsMenu();
            return true;
        }
        if (id == R.id.menu_remove_lock) {
            clearPassphrase();
            invalidateOptionsMenu();
            updateStatus();
            return true;
        }
        if (id == R.id.menu_move) {
            showMoveDialog();
            return true;
        }
        if (id == R.id.menu_delete) {
            if (mRowId != null) {
                mDb.deleteNote(mRowId, label);
            }
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ===== Мелочи =====

    /** «Перенести в другой раздел»: смена метки (вкладки) заметки. */
    private void showMoveDialog() {
        if (mRowId == null) {
            return; // несохранённая заметка — переносить пока нечего
        }
        LabelManager lm = new LabelManager(this,
                PreferenceManager.getDefaultSharedPreferences(this), mDb);
        Set<String> all = new LinkedHashSet<>();
        for (String l : lm.allLabels()) {
            if (!l.isEmpty()) {
                all.add(l);
            }
        }
        Cursor c = mDb.fetchNotes(new String[]{"labels"});
        if (c.moveToFirst()) {
            do {
                String s = c.getString(0);
                if (s != null) {
                    for (String p : s.split(":")) {
                        if (!p.isEmpty()) {
                            all.add(p);
                        }
                    }
                }
            } while (c.moveToNext());
        }
        c.close();
        final List<String> options = new ArrayList<>(all);
        String[] names = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            names[i] = lm.labelName(options.get(i));
        }
        final String[] chosen = {label};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.menu_move)
                .setSingleChoiceItems(names, Math.max(0, options.indexOf(label)),
                        (d, which) -> chosen[0] = options.get(which))
                .setPositiveButton(R.string.alert_dialog_ok, (d, which) -> {
                    String target = chosen[0];
                    if (target != null) {
                        mDb.updateNoteLabels(mRowId, ":" + target + ":");
                        label = target;
                        toast(getString(R.string.note_moved));
                    }
                })
                .setNegativeButton(R.string.alert_dialog_cancel, null)
                .show();
    }

    /** Стрелка у поля заголовка: свернуть/развернуть multiline (по умолчанию развернуто). */
    private void toggleTitleExpanded() {
        titleExpanded = !titleExpanded;
        applyTitleExpandState();
    }

    private void applyTitleExpandState() {
        // явное переключение «одна строка» <-> «много строк»
        if (titleExpanded) {
            mTitle.setMaxLines(12);
            mTitle.setHorizontallyScrolling(false);
            mTitle.setEllipsize(null);
        } else {
            mTitle.setMaxLines(1);
            mTitle.setHorizontallyScrolling(true);
            mTitle.setEllipsize(TextUtils.TruncateAt.END);
        }
        mTitleExpand.setImageResource(titleExpanded
                ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        mTitleExpand.setVisibility(View.VISIBLE);
    }

    private void updateStatus() {
        if (mode == MODE_ENCRYPTED) {
            statusView.setText(R.string.locked);
            statusView.setVisibility(View.VISIBLE);
        } else {
            statusView.setVisibility(View.GONE);
        }
    }

    /**
     * После открытия клавиатуры доскролливает ScrollView так, чтобы строка с курсором
     * была видна (на edge-to-edge adjustResize игнорируется, поэтому считаем сами).
     */
    private void ensureCaretVisible() {
        scrollBody.postDelayed(() -> {
            View focus = getCurrentFocus();
            if (!(focus instanceof EditText)) {
                return;
            }
            EditText et = (EditText) focus;
            int caretY = et.getTop();
            android.text.Layout layout = et.getLayout();
            if (layout != null && et.length() > 0) {
                int line = layout.getLineForOffset(Math.max(0, et.getSelectionStart()));
                Rect lineRect = new Rect();
                et.getLineBounds(line, lineRect);
                caretY = et.getTop() + lineRect.top;
            }
            int scrollY = scrollBody.getScrollY();
            int height = scrollBody.getHeight();
            int etBottom = et.getTop() + et.getHeight();
            if (caretY < scrollY) {
                scrollBody.scrollTo(0, et.getTop());
            } else if (caretY > scrollY + height) {
                int desired = caretY - height / 3;
                scrollBody.scrollTo(0, Math.max(0, Math.min(desired, etBottom - height)));
            }
        }, 120);
    }

    private void toast(String msg) {
        if (toast != null) {
            toast.cancel();
        }
        toast = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
        toast.show();
    }

    private void showKeyboard(EditText et) {
        et.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 150);
    }

    private void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }
}
