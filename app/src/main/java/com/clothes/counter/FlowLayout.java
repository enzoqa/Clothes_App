package com.clothes.counter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** 自动换行的标签容器（尺码标签用）。 */
public class FlowLayout extends ViewGroup {

    private final int hGap;
    private final int vGap;

    public FlowLayout(Context c, float hGapDp, float vGapDp) {
        super(c);
        hGap = Ui.dp(c, hGapDp);
        vGap = Ui.dp(c, vGapDp);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int avail = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int x = 0, y = 0, lineH = 0;

        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            measureChild(ch, MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST), heightSpec);
            int cw = ch.getMeasuredWidth();
            int chh = ch.getMeasuredHeight();
            if (x > 0 && x + cw > avail) {
                x = 0;
                y += lineH + vGap;
                lineH = 0;
            }
            x += cw + hGap;
            if (chh > lineH) lineH = chh;
        }

        int h = y + lineH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(width, resolveSize(h, heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int avail = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int padL = getPaddingLeft(), padT = getPaddingTop();
        int x = 0, y = 0, lineH = 0;

        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            int cw = ch.getMeasuredWidth();
            int chh = ch.getMeasuredHeight();
            if (x > 0 && x + cw > avail) {
                x = 0;
                y += lineH + vGap;
                lineH = 0;
            }
            ch.layout(padL + x, padT + y, padL + x + cw, padT + y + chh);
            x += cw + hGap;
            if (chh > lineH) lineH = chh;
        }
    }
}
