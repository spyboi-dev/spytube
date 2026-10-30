package com.wiisoft.liquidglass;

import android.app.Activity;
import android.os.IBinder;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

/* loaded from: classes.dex */
public final class ExtraWindowHost {
    private static ViewGroup sOverlayRoot;

    public static ViewGroup obtain(Activity activity) {
        ViewGroup viewGroup = sOverlayRoot;
        if (viewGroup != null) {
            boolean isAttachedToWindow = viewGroup.isAttachedToWindow();
            IBinder iBinder = ((WindowManager.LayoutParams) sOverlayRoot.getLayoutParams()).token;
            IBinder windowToken = activity.getWindow().getDecorView().getWindowToken();
            if (!isAttachedToWindow || iBinder != windowToken) {
                activity.getWindowManager().removeViewImmediate(sOverlayRoot);
                sOverlayRoot = null;
            }
        }
        if (sOverlayRoot == null) {
            WindowManager windowManager = activity.getWindowManager();
            FrameLayout frameLayout = new FrameLayout(activity);
            WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(-1, -1, 1000, 536, -3);
            layoutParams.token = activity.getWindow().getDecorView().getWindowToken();
            layoutParams.gravity = 8388659;
            windowManager.addView(frameLayout, layoutParams);
            sOverlayRoot = frameLayout;
        }
        return sOverlayRoot;
    }

    public static void release(Activity activity) {
        if (sOverlayRoot != null) {
            activity.getWindowManager().removeViewImmediate(sOverlayRoot);
            sOverlayRoot = null;
        }
    }
}
