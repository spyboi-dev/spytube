package com.wiisoft.liquidglass;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.view.View;
import com.wiisoft.liquidglass.FallbackPipelineBase;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/* loaded from: classes.dex */
public final class FallbackPipelineSurface extends FallbackPipelineBase {
    private LiquidGlassConfig config;
    private final GLRenderer renderer;

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase, com.wiisoft.liquidglass.Pipeline
    public /* bridge */ /* synthetic */ void dispose() {
        super.dispose();
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase, com.wiisoft.liquidglass.Pipeline
    public /* bridge */ /* synthetic */ void draw(Canvas canvas) {
        super.draw(canvas);
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase, com.wiisoft.liquidglass.Pipeline
    public /* bridge */ /* synthetic */ void onPreDraw() {
        super.onPreDraw();
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase, com.wiisoft.liquidglass.Pipeline
    public /* bridge */ /* synthetic */ void onSizeChanged(int i, int i2) {
        super.onSizeChanged(i, i2);
    }

    public FallbackPipelineSurface(View view, View view2, LiquidGlassConfig liquidGlassConfig, float f, float f2, boolean z) {
        super(view, view2, liquidGlassConfig, f, f2, z);
        this.config = liquidGlassConfig;
        GLRenderer gLRenderer = new GLRenderer(liquidGlassConfig);
        this.renderer = gLRenderer;
        if (this.glView instanceof BlurGLSurfaceView) {
            BlurGLSurfaceView blurGLSurfaceView = (BlurGLSurfaceView) this.glView;
            blurGLSurfaceView.setRenderer(gLRenderer);
            blurGLSurfaceView.setRenderMode(1);
        }
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    View createGlView() {
        return new BlurGLSurfaceView(this.target.getContext());
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void requestResize(int i, int i2, int i3, int i4) {
        this.renderer.requestResize(i, i2, i3, i4);
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void requestExit() {
        this.renderer.requestExit();
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void queueBitmap(int i, int i2, Bitmap bitmap) {
        this.renderer.queueBitmap(i, i2, bitmap);
    }

    /* loaded from: classes.dex */
    private static class BlurGLSurfaceView extends GLSurfaceView {
        BlurGLSurfaceView(Context context) {
            super(context);
            setEGLContextClientVersion(2);
            setEGLConfigChooser(8, 8, 8, 8, 16, 0);
            setZOrderOnTop(true);
            getHolder().setFormat(-3);
        }
    }

    /* loaded from: classes.dex */
    private final class GLRenderer implements GLSurfaceView.Renderer {
        private final LiquidGlassConfig renderThreadConfig;
        private Renderer renderer;
        private final Object queueLock = new Object();
        private FallbackPipelineBase.Task pending = null;
        private int latestFrameIdSeen = -1;
        private final AtomicBoolean exitRequested = new AtomicBoolean(false);
        private int currentIdx = 0;
        long lastCaptureTs = 0;

        public GLRenderer(LiquidGlassConfig liquidGlassConfig) {
            this.renderThreadConfig = liquidGlassConfig;
            this.renderer = new Renderer(liquidGlassConfig);
        }

        void queueBitmap(int i, int i2, Bitmap bitmap) {
            synchronized (this.queueLock) {
                if (i > this.latestFrameIdSeen) {
                    this.pending = new FallbackPipelineBase.Task(i, i2, bitmap);
                    this.latestFrameIdSeen = i;
                }
            }
        }

        void requestResize(int i, int i2, int i3, int i4) {
            this.renderer.setCapSize(i, i2);
            this.renderer.setViewSize(i3, i4);
            this.renderer.recreateGlResources();
        }

        void requestExit() {
            this.exitRequested.set(true);
        }

        @Override // android.opengl.GLSurfaceView.Renderer
        public void onSurfaceCreated(GL10 gl10, EGLConfig eGLConfig) {
            this.renderer.onSurfaceCreate();
        }

        @Override // android.opengl.GLSurfaceView.Renderer
        public void onSurfaceChanged(GL10 gl10, int i, int i2) {
            this.renderer.setViewSize(i, i2);
        }

        @Override // android.opengl.GLSurfaceView.Renderer
        public void onDrawFrame(GL10 gl10) {
            FallbackPipelineBase.Task task;
            if (this.exitRequested.get()) {
                return;
            }
            long uptimeMillis = SystemClock.uptimeMillis();
            boolean z = uptimeMillis - this.lastCaptureTs > ((long) this.renderThreadConfig.getPC_CAPTURE_INTERVAL_MS());
            if (FallbackPipelineSurface.this.pixelCopy && z) {
                FallbackPipelineSurface.this.captureWithPixelCopy();
                this.lastCaptureTs = uptimeMillis;
            }
            float sigma = this.renderThreadConfig.getSIGMA();
            if (sigma != this.renderer.sigmaInUse) {
                this.renderer.chooseLevelsForSigma(sigma);
                this.renderer.sigmaInUse = sigma;
            }
            synchronized (this.queueLock) {
                task = this.pending;
                this.pending = null;
            }
            if (task != null) {
                this.renderer.uploadToTexture(task.idx, task.bmp);
                this.currentIdx = task.idx;
            }
            this.renderer.drawLiquidGlass(this.currentIdx);
        }
    }
}
