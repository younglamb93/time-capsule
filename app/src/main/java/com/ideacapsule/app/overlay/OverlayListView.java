package com.ideacapsule.app.overlay;

import android.content.Context;
import android.util.AttributeSet;

import androidx.recyclerview.widget.RecyclerView;

public final class OverlayListView extends RecyclerView {
    private int maxHeight = Integer.MAX_VALUE;

    public OverlayListView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setMaxHeight(int maxHeight) {
        this.maxHeight = maxHeight;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int limit = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? maxHeight : Math.min(MeasureSpec.getSize(heightMeasureSpec), maxHeight);
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
    }
}
