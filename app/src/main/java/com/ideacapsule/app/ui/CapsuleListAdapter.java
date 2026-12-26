package com.ideacapsule.app.ui;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.ideacapsule.app.R;
import com.ideacapsule.app.data.entity.Capsule;
import com.ideacapsule.app.data.entity.Category;

import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

final class CapsuleListAdapter extends ListAdapter<Capsule, CapsuleListAdapter.Row> {
    private final Map<String, Category> categories = new HashMap<>();
    private final Consumer<Capsule> open;
    private final Consumer<Capsule> actions;
    private final DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);

    CapsuleListAdapter(Consumer<Capsule> open, Consumer<Capsule> actions) {
        super(new DiffUtil.ItemCallback<>() {
            @Override
            public boolean areItemsTheSame(@NonNull Capsule first, @NonNull Capsule second) {
                return first.id.equals(second.id);
            }

            @Override
            public boolean areContentsTheSame(@NonNull Capsule first, @NonNull Capsule second) {
                return first.updatedAt == second.updatedAt
                        && first.sortOrder == second.sortOrder
                        && Objects.equals(first.categoryId, second.categoryId);
            }
        });
        this.open = open;
        this.actions = actions;
    }

    void show(List<Capsule> records, List<Category> values) {
        boolean categoriesChanged = categories.size() != values.size();
        for (Category category : values) {
            Category old = categories.get(category.id);
            categoriesChanged |= old == null || old.color != category.color || !old.name.equals(category.name);
        }
        categories.clear();
        for (Category category : values) categories.put(category.id, category);
        if (categoriesChanged && getItemCount() != 0) notifyItemRangeChanged(0, getItemCount());
        submitList(records);
    }

    @NonNull
    @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_capsule, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Row row, int position) {
        Capsule capsule = getItem(position);
        Category category = categories.get(capsule.categoryId);
        int color = capsule.color != 0 ? capsule.color : category != null ? category.color : 0xFF137D68;
        GradientDrawable marker = new GradientDrawable();
        marker.setCornerRadius(20);
        marker.setColor(color);
        row.marker.setBackground(marker);
        String preview = capsule.title.trim().isEmpty() ? capsule.content : capsule.title;
        if (preview.trim().isEmpty()) preview = "附件胶囊";
        row.preview.setText(preview);
        StringBuilder detail = new StringBuilder();
        if (category != null) detail.append(category.name).append("  ·  ");
        detail.append(dates.format(new Date(capsule.createdAt)));
        if (capsule.pinned) detail.append("  ·  置顶");
        if (capsule.type == Capsule.TYPE_TODO) detail.append(capsule.completed ? "  ·  已完成" : "  ·  待办");
        if (capsule.urgent) detail.append("  ·  紧急");
        if (capsule.reminderTime != null) detail.append("  ·  提醒");
        row.metadata.setText(detail);
        row.itemView.setOnClickListener(view -> open.accept(capsule));
        row.itemView.setOnLongClickListener(view -> {
            actions.accept(capsule);
            return true;
        });
        row.more.setOnClickListener(view -> actions.accept(capsule));
    }

    static final class Row extends RecyclerView.ViewHolder {
        final View marker;
        final TextView preview;
        final TextView metadata;
        final View more;

        Row(View view) {
            super(view);
            marker = view.findViewById(R.id.item_marker);
            preview = view.findViewById(R.id.item_preview);
            metadata = view.findViewById(R.id.item_metadata);
            more = view.findViewById(R.id.item_more);
        }
    }
}
