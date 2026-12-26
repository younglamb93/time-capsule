package com.ideacapsule.app.overlay;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

final class OverlayCapsuleAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int PREVIEW_LENGTH = 300;
    private static final int VIEW_COLLAPSED = 0;
    private static final int VIEW_EXPANDED = 1;

    interface ExpandedBinder {
        void bind(View view, Capsule capsule);
    }

    private final List<Row> rows = new ArrayList<>();
    private final Context context;
    private final Consumer<Capsule> open;
    private final ExpandedBinder expandedBinder;
    private String expandedId;

    OverlayCapsuleAdapter(Context context, Consumer<Capsule> open, ExpandedBinder expandedBinder) {
        this.context = context;
        this.open = open;
        this.expandedBinder = expandedBinder;
    }

    void setExpanded(String id) {
        String previous = expandedId;
        expandedId = id;
        int oldPosition = positionOf(previous);
        if (oldPosition != RecyclerView.NO_POSITION) notifyItemChanged(oldPosition);
        int newPosition = positionOf(id);
        if (newPosition != RecyclerView.NO_POSITION) notifyItemChanged(newPosition);
    }

    int expandedPosition() {
        return positionOf(expandedId);
    }

    private int positionOf(String id) {
        if (id == null) return RecyclerView.NO_POSITION;
        for (int index = 0; index < rows.size(); index++) {
            if (id.equals(rows.get(index).capsule.id)) return index;
        }
        return RecyclerView.NO_POSITION;
    }

    void setItems(List<Capsule> capsules, Map<String, Category> categories) {
        List<Row> next = new ArrayList<>(capsules.size());
        for (Capsule capsule : capsules) next.add(new Row(context, capsule, categories.get(capsule.categoryId)));
        DiffUtil.DiffResult changes = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return rows.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                return Objects.equals(rows.get(oldItemPosition).capsule.id, next.get(newItemPosition).capsule.id);
            }

            @Override
            public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                Row old = rows.get(oldItemPosition);
                Row replacement = next.get(newItemPosition);
                return old.color == replacement.color && old.preview.equals(replacement.preview);
            }
        });
        rows.clear();
        rows.addAll(next);
        changes.dispatchUpdatesTo(this);
    }

    boolean move(int from, int to) {
        if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION || from == to
                || rows.get(from).capsule.pinned != rows.get(to).capsule.pinned) return false;
        rows.add(to, rows.remove(from));
        notifyItemMoved(from, to);
        return true;
    }

    List<String> order() {
        List<String> ids = new ArrayList<>(rows.size());
        for (Row row : rows) ids.add(row.capsule.id);
        return ids;
    }

    @Override
    public int getItemViewType(int position) {
        String id = rows.get(position).capsule.id;
        return id.equals(expandedId) ? VIEW_EXPANDED : VIEW_COLLAPSED;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_EXPANDED) {
            return new Expanded(inflater.inflate(R.layout.overlay_expanded, parent, false));
        }
        Card card = new Card(inflater.inflate(R.layout.overlay_capsule, parent, false));
        card.itemView.setOnClickListener(view -> {
            int position = card.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) open.accept(rows.get(position).capsule);
        });
        return card;
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof Expanded) {
            expandedBinder.bind(holder.itemView, row.capsule);
            return;
        }
        Card card = (Card) holder;
        card.preview.setText(row.preview);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(row.color == 0 ? MaterialColors.getColor(card.itemView,
                androidx.appcompat.R.attr.colorPrimary) : row.color);
        card.color.setBackground(dot);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static String metadata(Context context, Capsule capsule, Category category) {
        List<String> details = new ArrayList<>();
        details.add(DateUtils.formatDateTime(context, capsule.createdAt,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH));
        if (category != null) details.add(category.name);
        if (capsule.pinned) details.add(context.getString(R.string.overlay_status_pin));
        if (capsule.type == Capsule.TYPE_TODO) {
            details.add(context.getString(capsule.completed ? R.string.overlay_status_done : R.string.overlay_status_todo));
        }
        if (capsule.urgent) details.add(context.getString(R.string.overlay_status_urgent));
        if (capsule.archived) details.add(context.getString(R.string.overlay_status_archive));
        return String.join(" · ", details);
    }

    private static String previewText(String text) {
        String flat = text.replace('\n', ' ').replace('\r', ' ').trim();
        if (flat.length() <= PREVIEW_LENGTH) return flat;
        int end = Character.isHighSurrogate(flat.charAt(PREVIEW_LENGTH - 1))
                ? PREVIEW_LENGTH - 1 : PREVIEW_LENGTH;
        return flat.substring(0, end) + "…";
    }

    private static final class Row {
        private final Capsule capsule;
        private final String preview;
        private final int color;

        private Row(Context context, Capsule capsule, Category category) {
            this.capsule = capsule;
            String text = capsule.title.isEmpty()
                    ? context.getString(R.string.overlay_untitled) : capsule.title;
            preview = previewText(text);
            color = capsule.color != 0 ? capsule.color : category == null ? 0 : category.color;
        }
    }

    static final class Card extends RecyclerView.ViewHolder {
        private final TextView preview;
        private final View color;

        private Card(View view) {
            super(view);
            preview = view.findViewById(R.id.overlay_capsule_content);
            color = view.findViewById(R.id.overlay_capsule_color);
        }
    }

    static final class Expanded extends RecyclerView.ViewHolder {
        private Expanded(View view) {
            super(view);
        }
    }
}
