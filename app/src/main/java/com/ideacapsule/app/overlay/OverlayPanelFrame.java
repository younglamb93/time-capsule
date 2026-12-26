package com.ideacapsule.app.overlay;

import android.content.Context;
import android.os.Build;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

public final class OverlayPanelFrame extends LinearLayout {
    private Runnable dismiss;
    private Runnable back;
    private Runnable windowFocused;
    private OnBackInvokedCallback invokedCallback;
    private OnBackInvokedDispatcher dispatcher;
    private boolean left;
    private boolean editing;
    private float downX;
    private float downY;
    private int maxHeight = Integer.MAX_VALUE;

    public OverlayPanelFrame(Context context, AttributeSet attributes) {
        super(context, attributes);
    }

    void configure(Runnable dismiss, Runnable back, Runnable windowFocused) {
        this.dismiss = dismiss;
        this.back = back;
        this.windowFocused = windowFocused;
    }

    void setGeometry(boolean left, int maxHeight) {
        this.left = left;
        this.maxHeight = maxHeight;
        requestLayout();
    }

    void setEditing(boolean editing) {
        this.editing = editing;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int limit = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? maxHeight : Math.min(MeasureSpec.getSize(heightMeasureSpec), maxHeight);
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Build.VERSION.SDK_INT >= 33 && back != null) {
            dispatcher = findOnBackInvokedDispatcher();
            if (dispatcher != null) {
                invokedCallback = back::run;
                dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        invokedCallback);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 33 && dispatcher != null && invokedCallback != null) {
            dispatcher.unregisterOnBackInvokedCallback(invokedCallback);
            invokedCallback = null;
            dispatcher = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus && windowFocused != null) windowFocused.run();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && back != null) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) back.run();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE && dismiss != null) {
            dismiss.run();
            return true;
        }
        if (!editing && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
        }
        if (!editing && event.getActionMasked() == MotionEvent.ACTION_UP && dismiss != null) {
            float distanceX = event.getRawX() - downX;
            float distanceY = event.getRawY() - downY;
            float threshold = 40 * getResources().getDisplayMetrics().density;
            if ((left ? -distanceX : distanceX) > threshold
                    && Math.abs(distanceX) > Math.abs(distanceY) * 1.5f) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                dismiss.run();
                return true;
            }
        }
        return super.dispatchTouchEvent(event);
    }
}
