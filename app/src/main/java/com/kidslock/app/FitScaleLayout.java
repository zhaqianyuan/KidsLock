package com.kidslock.app;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * 按屏幕大小等比缩放子 View 的容器。
 *
 * 手机等小屏上答题页内容可能超过屏幕高度：这里不滚动，而是先把子 View
 * 按自然尺寸测量，再整体等比缩放到屏幕内（保持横屏布局），
 * 这样底部的按钮/数字键盘始终可见。
 */
public class FitScaleLayout extends FrameLayout {

    public FitScaleLayout(Context context) {
        super(context);
        init();
    }

    public FitScaleLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public FitScaleLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);

        int pad = (int) (8 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;

            // match_parent 的子 View 撑满宽度；wrap_content 的按自然尺寸测量后再缩放
            boolean fillWidth = child.getLayoutParams() != null
                    && child.getLayoutParams().width == LayoutParams.MATCH_PARENT;
            child.measure(
                    fillWidth
                            ? MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
                            : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));

            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (cw <= 0 || ch <= 0) continue;

            float sx = fillWidth
                    ? (cw <= width ? 1f : width / (float) cw)
                    : (cw <= width - pad * 2 ? 1f : (width - pad * 2) / (float) cw);
            float sy = ch <= height - pad * 2 ? 1f : (height - pad * 2) / (float) ch;
            float scale = Math.min(1f, Math.min(sx, sy));
            child.setPivotX(cw / 2f);
            child.setPivotY(ch / 2f);
            child.setScaleX(scale);
            child.setScaleY(scale);
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        int height = bottom - top;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            // 默认居中；子 View 显式设置 layout_gravity 时按重力摆放（如左上角徽章）
            FrameLayout.LayoutParams lp = child.getLayoutParams() instanceof FrameLayout.LayoutParams
                    ? (FrameLayout.LayoutParams) child.getLayoutParams() : null;
            int gravity = (lp == null || lp.gravity == -1) ? Gravity.CENTER : lp.gravity;
            Rect out = new Rect();
            Gravity.apply(gravity, cw, ch, new Rect(0, 0, width, height),
                    lp == null ? 0 : lp.leftMargin,
                    lp == null ? 0 : lp.topMargin, out);
            child.layout(out.left, out.top, out.right, out.bottom);
        }
    }
}
