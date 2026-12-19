package com.android.demo.notepad4;

import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/**
 * Адаптер списка разделов (страница «Разделы»).
 * Строка: название + справа значок-ручка для перетаскивания.
 */
public class SectionsAdapter extends RecyclerView.Adapter<SectionsAdapter.Holder> {

    public interface OnSectionClick {
        void onSectionClick(int index);
    }

    /**
     * Заполняется при ACTION_DOWN на значке-ручке строки.
     * ItemTouchHelper.getMovementFlags() разрешает перетаскивание только этому ViewHolder,
     * поэтому тянуть строку можно исключительно за ручку справа.
     */
    public RecyclerView.ViewHolder dragCandidate;

    private final List<String> items;
    private final OnSectionClick listener;

    public SectionsAdapter(List<String> items, OnSectionClick listener) {
        this.items = items;
        this.listener = listener;
    }

    public List<String> items() {
        return items;
    }

    public void reload(List<String> newItems) {
        dragCandidate = null;
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    public void move(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size() || from == to) {
            return;
        }
        String item = items.remove(from);
        items.add(to, item);
        notifyItemMoved(from, to);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.row_section, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        holder.name.setText(items.get(holder.getBindingAdapterPosition()));
        holder.itemView.setOnClickListener(v ->
                listener.onSectionClick(holder.getBindingAdapterPosition()));
        holder.handle.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragCandidate = holder;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragCandidate == holder) {
                        dragCandidate = null;
                    }
                    break;
                default:
                    break;
            }
            return false; // событие уходит дальше — обычная прокрутка/клик работают
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final ImageView handle;

        Holder(View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.section_name);
            handle = itemView.findViewById(R.id.drag_handle);
        }
    }
}
