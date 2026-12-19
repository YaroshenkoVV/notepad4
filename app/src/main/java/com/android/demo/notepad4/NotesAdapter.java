package com.android.demo.notepad4;

import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Список заметок — замена оригинальной связке SimpleCursorAdapter + NoteViewBinder.
 * Дополнительно: раскрываемый длинный заголовок (стрелка), масштаб текста из настроек,
 * вкл/выкл сниппетов.
 */
public class NotesAdapter extends RecyclerView.Adapter<NotesAdapter.NoteHolder> {

    public static class NoteItem {
        public long id;
        public String title = "";
        public String body = "";
        public int mode;
        public String date;
    }

    public interface OnNoteInteraction {
        void onNoteClick(long id);
        void onNoteLongClick(long id);
    }

    private static final SimpleDateFormat DB_FORMAT =
            new SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.US);

    private final List<NoteItem> items = new ArrayList<>();
    private final OnNoteInteraction listener;
    private final SharedPreferences prefs;
    private final Set<Long> expandedIds = new HashSet<>();

    private float textScale = 1f;
    private boolean showSnippets = true;

    public NotesAdapter(OnNoteInteraction listener, SharedPreferences prefs) {
        this.listener = listener;
        this.prefs = prefs;
    }

    /** Перечитать параметры отображения из настроек (перед обновлением списка). */
    public void reloadOptions() {
        float f = 1f;
        try {
            f = Float.parseFloat(prefs.getString("text_size", "1"));
            if (f <= 0.3f || f > 3f) {
                f = 1f;
            }
        } catch (Exception ignored) {
        }
        this.textScale = f;
        this.showSnippets = prefs.getBoolean("show_snippets", true);
    }

    public void setItems(List<NoteItem> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public NoteHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.row_note, parent, false);
        return new NoteHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull NoteHolder holder, int position) {
        final NoteItem item = items.get(position);
        final long noteId = item.id;

        holder.title.setText(item.title);
        holder.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16 * textScale);
        holder.snippet.setText(item.body);
        holder.snippet.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14 * textScale);
        holder.snippet.setVisibility(showSnippets
                && item.body != null && !item.body.isEmpty()
                ? View.VISIBLE : View.GONE);
        holder.date.setText(formatDate(item.date));
        holder.date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12 * textScale);
        holder.lockIcon.setVisibility(item.mode == 1 ? View.VISIBLE : View.GONE);

        final boolean isExpanded = expandedIds.contains(noteId);
        holder.title.setMaxLines(isExpanded ? 6 : 1);
        holder.title.setEllipsize(TextUtils.TruncateAt.END);
        holder.expand.setImageResource(isExpanded
                ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        holder.expand.setVisibility(View.INVISIBLE);

        holder.itemView.setOnClickListener(v -> listener.onNoteClick(noteId));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onNoteLongClick(noteId);
            return true;
        });
        holder.expand.setOnClickListener(v -> {
            if (expandedIds.contains(noteId)) {
                expandedIds.remove(noteId);
            } else {
                expandedIds.add(noteId);
            }
            int pos = holder.getBindingAdapterPosition();
            if (pos >= 0) {
                notifyItemChanged(pos);
            }
        });

        // стрелку показываем, если заголовок реально не влезает (после раскладки)
        final int bindPos = position;
        holder.title.post(() -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != bindPos || pos < 0 || pos >= items.size()
                    || items.get(pos).id != noteId) {
                return; // view переиспользована для другой заметки
            }
            if (isExpanded) {
                holder.expand.setVisibility(View.VISIBLE);
            } else {
                android.text.Layout layout = holder.title.getLayout();
                boolean truncated = layout != null && layout.getEllipsisCount(0) > 0;
                holder.expand.setVisibility(truncated ? View.VISIBLE : View.INVISIBLE);
            }
        });
    }

    /** Как в оригинальном NoteViewBinder: "MM/dd/yyyy HH:mm" -> локальная дата. */
    private static String formatDate(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) {
            return "";
        }
        try {
            synchronized (DB_FORMAT) {
                Date d = DB_FORMAT.parse(dateStr);
                return DateFormat.getDateInstance().format(d);
            }
        } catch (Exception e) {
            return dateStr.substring(0, Math.min(10, dateStr.length()));
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class NoteHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView snippet;
        final TextView date;
        final ImageView lockIcon;
        final ImageView expand;

        NoteHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.note_title);
            snippet = itemView.findViewById(R.id.note_snippet);
            date = itemView.findViewById(R.id.note_date);
            lockIcon = itemView.findViewById(R.id.lock_icon);
            expand = itemView.findViewById(R.id.title_expand);
        }
    }
}
