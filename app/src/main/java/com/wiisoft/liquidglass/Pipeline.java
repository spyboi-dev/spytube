package com.wiisoft.liquidglass;

import android.graphics.Canvas;

/* loaded from: classes.dex */
public interface Pipeline {
    void dispose();

    void draw(Canvas canvas);

    void onPreDraw();

    void onSizeChanged(int i, int i2);
}
