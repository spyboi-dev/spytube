package com.wiisoft.liquidglass;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import java.util.concurrent.atomic.AtomicInteger;

/* JADX INFO: Access modifiers changed from: package-private */
/* loaded from: classes.dex */
public abstract class FallbackPipelineBase implements Pipeline {
    private Bitmap bmpA;
    private Bitmap bmpB;
    private Bitmap bmpC;
    private Canvas captureCanvas;
    protected final LiquidGlassConfig config;
    private Handler copyHandler;
    private HandlerThread copyThread;
    protected final View glView;
    protected final View host;
    boolean pixelCopy;
    private final float scale;
    protected volatile float sigmaPx;
    protected final View target;
    private final AtomicInteger frameIdGen = new AtomicInteger();
    private final int[] loc = new int[2];
    int[] tp = new int[2];
    int[] hp = new int[2];
    private final Rect tmpRect = new Rect();
    private int front = 0;
    private boolean alive = true;

    abstract View createGlView();

    @Override // com.wiisoft.liquidglass.Pipeline
    public void draw(Canvas canvas) {
    }

    abstract void queueBitmap(int i, int i2, Bitmap bitmap);

    abstract void requestExit();

    abstract void requestResize(int i, int i2, int i3, int i4);

    public FallbackPipelineBase(View view, View view2, LiquidGlassConfig liquidGlassConfig, float f, float f2, boolean z) {
        this.host = view;
        this.target = view2;
        this.config = liquidGlassConfig;
        this.sigmaPx = f;
        this.scale = Math.max(0.1f, Math.min(f2, 1.0f));
        this.pixelCopy = z;
        View createGlView = createGlView();
        this.glView = createGlView;
        ((ViewGroup) view).addView(createGlView, new ViewGroup.LayoutParams(-1, -1));
        if (this.pixelCopy) {
            HandlerThread handlerThread = new HandlerThread("BlurPixelCopy");
            this.copyThread = handlerThread;
            handlerThread.start();
            this.copyHandler = new Handler(this.copyThread.getLooper());
        }
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void onPreDraw() {
        if (!this.alive || this.bmpA == null) {
            return;
        }
        captureFrame();
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void onSizeChanged(int i, int i2) {
        if (i == 0 || i2 == 0) {
            return;
        }
        int max = Math.max(1, Math.round(i * this.scale));
        int max2 = Math.max(1, Math.round(i2 * this.scale));
        recycleBitmaps();
        Bitmap.Config config = this.config.isUSE_BITMAP_565() ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
        this.bmpA = Bitmap.createBitmap(max, max2, config);
        this.bmpB = Bitmap.createBitmap(max, max2, config);
        if (this.pixelCopy) {
            this.bmpC = Bitmap.createBitmap(max, max2, config);
        }
        this.captureCanvas = new Canvas();
        requestResize(max, max2, i, i2);
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void dispose() {
        this.alive = false;
        recycleBitmaps();
        HandlerThread handlerThread = this.copyThread;
        if (handlerThread != null) {
            handlerThread.quitSafely();
        }
        requestExit();
        if (this.glView.getParent() instanceof ViewGroup) {
            ((ViewGroup) this.glView.getParent()).removeView(this.glView);
        }
    }

    private void captureFrame() {
        if (this.pixelCopy) {
            return;
        }
        captureLegacyCanvas();
    }

    /* JADX INFO: Access modifiers changed from: protected */
    public void captureWithPixelCopy() {
        final Bitmap bitmap;
        if (this.alive) {
            final int i = this.front ^ 1;
            if (i == 0) {
                bitmap = this.bmpA;
            } else {
                bitmap = i == 1 ? this.bmpB : this.bmpC;
            }
            this.host.getLocationInWindow(this.loc);
            this.tmpRect.left = this.loc[0];
            this.tmpRect.top = this.loc[1];
            Rect rect = this.tmpRect;
            rect.right = rect.left + this.host.getWidth();
            Rect rect2 = this.tmpRect;
            rect2.bottom = rect2.top + this.host.getHeight();
            Activity activity = getActivity();
            if (activity == null || activity.getWindow() == null) {
                return;
            }
            final int incrementAndGet = this.frameIdGen.incrementAndGet();
            try {
                PixelCopy.request(activity.getWindow(), this.tmpRect, bitmap, new PixelCopy.OnPixelCopyFinishedListener() { // from class: com.wiisoft.liquidglass.FallbackPipelineBase$$ExternalSyntheticLambda0
                    @Override // android.view.PixelCopy.OnPixelCopyFinishedListener
                    public final void onPixelCopyFinished(int i2) {
                        FallbackPipelineBase.this.lambda$captureWithPixelCopy$0(incrementAndGet, i, bitmap, i2);
                    }
                }, this.copyHandler);
            } catch (Throwable unused) {
            }
        }
    }

    private Activity getActivity() {
        android.content.Context ctx = this.target.getContext();
        while (ctx instanceof android.content.ContextWrapper) {
            if (ctx instanceof Activity) {
                return (Activity) ctx;
            }
            ctx = ((android.content.ContextWrapper) ctx).getBaseContext();
        }
        return null;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ void lambda$captureWithPixelCopy$0(int i, int i2, Bitmap bitmap, int i3) {
        if (i3 == 0 && this.alive) {
            queueBitmap(i, i2, bitmap);
            this.front = i2;
        }
    }

    private void captureLegacyCanvas() {
        int i = this.front ^ 1;
        Bitmap bitmap = i == 0 ? this.bmpA : this.bmpB;
        this.captureCanvas.setBitmap(bitmap);
        this.captureCanvas.save();
        this.target.getLocationInWindow(this.tp);
        this.host.getLocationInWindow(this.hp);
        Canvas canvas = this.captureCanvas;
        float f = this.scale;
        canvas.scale(f, f);
        Canvas canvas2 = this.captureCanvas;
        int i2 = this.hp[0];
        int[] iArr = this.tp;
        canvas2.translate(-(i2 - iArr[0]), -(this.hp[1] - iArr[1]));
        try {
            this.target.draw(this.captureCanvas);
        } catch (Throwable ignored) {
        }
        this.captureCanvas.restore();
        queueBitmap(this.frameIdGen.incrementAndGet(), i, bitmap);
        this.front = i;
    }

    private void recycleBitmaps() {
        Bitmap bitmap = this.bmpA;
        if (bitmap != null) {
            bitmap.recycle();
        }
        Bitmap bitmap2 = this.bmpB;
        if (bitmap2 != null) {
            bitmap2.recycle();
        }
        Bitmap bitmap3 = this.bmpC;
        if (bitmap3 != null) {
            bitmap3.recycle();
        }
        this.bmpC = null;
        this.bmpB = null;
        this.bmpA = null;
    }

    /* loaded from: classes.dex */
    protected static final class Task {
        final Bitmap bmp;
        final int id;
        final int idx;

        /* JADX INFO: Access modifiers changed from: package-private */
        public Task(int i, int i2, Bitmap bitmap) {
            this.id = i;
            this.idx = i2;
            this.bmp = bitmap;
        }
    }
}
