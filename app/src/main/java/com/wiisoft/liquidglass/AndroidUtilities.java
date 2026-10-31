package com.wiisoft.liquidglass;

import android.content.Context;

/* loaded from: classes.dex */
public class AndroidUtilities {
    public static float dp2px(Context context, float f) {
        if (f == 0.0f) {
            return 0.0f;
        }
        return context.getResources().getDisplayMetrics().density * f;
    }
}
