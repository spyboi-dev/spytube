package com.wiisoft.liquidglass;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.TextureView;
import android.view.View;
import com.wiisoft.liquidglass.FallbackPipelineBase;
import com.wiisoft.liquidglass.FallbackPipelineTexture;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

/* JADX INFO: Access modifiers changed from: package-private */
/* loaded from: classes.dex */
public final class FallbackPipelineTexture extends FallbackPipelineBase {
    private final LiquidGlassConfig config;
    private final RenderThread glThread;

    /* JADX INFO: Access modifiers changed from: package-private */
    public FallbackPipelineTexture(View view, View view2, LiquidGlassConfig liquidGlassConfig, float f, float f2, boolean z) {
        super(view, view2, liquidGlassConfig, f, f2, z);
        this.config = liquidGlassConfig;
        RenderThread renderThread = new RenderThread(liquidGlassConfig);
        this.glThread = renderThread;
        if (this.glView instanceof BlurTextureView) {
            BlurTextureView blurTextureView = (BlurTextureView) this.glView;
            blurTextureView.setSurfaceTextureListener(renderThread);
            blurTextureView.setOpaque(false);
        }
        renderThread.start();
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    View createGlView() {
        return new BlurTextureView(this.target.getContext());
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void requestResize(int i, int i2, int i3, int i4) {
        this.glThread.requestResize(i, i2, i3, i4);
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void requestExit() {
        this.glThread.requestExit();
    }

    @Override // com.wiisoft.liquidglass.FallbackPipelineBase
    void queueBitmap(int i, int i2, Bitmap bitmap) {
        this.glThread.queueBitmap(i, i2, bitmap);
    }

    /* loaded from: classes.dex */
    private static final class BlurTextureView extends TextureView {
        BlurTextureView(Context context) {
            super(context);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* loaded from: classes.dex */
    public final class RenderThread extends Thread implements TextureView.SurfaceTextureListener {
        private static final int MSG_DRAW = 1;
        private EGLContext ctx;
        private EGLDisplay dpy;
        private Handler drawHandler;
        private EGL10 egl;
        private Handler glHandler;
        private final LiquidGlassConfig renderThreadConfig;
        private Renderer renderer;
        private EGLSurface surf;
        private SurfaceTexture surfaceTex;
        private final Object queueLock = new Object();
        private final AtomicBoolean resizeReq = new AtomicBoolean();
        private FallbackPipelineBase.Task pending = null;
        private int latestFrameIdSeen = -1;
        private long fpsWindowStartMs = 0;
        private int drawsInWindow = 0;
        private int uploadsInWindow = 0;
        long lastCaptureTs = 0;
        private int currentTexIdx = 0;
        private final Choreographer choreographer = Choreographer.getInstance();
        private final Choreographer.FrameCallback cb = new Choreographer.FrameCallback() { // from class: com.wiisoft.liquidglass.FallbackPipelineTexture.RenderThread.1
            @Override // android.view.Choreographer.FrameCallback
            public void doFrame(long j) {
                RenderThread.this.drawHandler.obtainMessage(1, (int) j, 0).sendToTarget();
            }
        };
        private final Runnable drawRunnable = new Runnable() { // from class: com.wiisoft.liquidglass.FallbackPipelineTexture$RenderThread$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                FallbackPipelineTexture.RenderThread.this.lambda$new$0();
            }
        };
        private boolean firstFrameReady = false;

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ void lambda$new$0() {
            this.glHandler.obtainMessage(1).sendToTarget();
        }

        public RenderThread(LiquidGlassConfig liquidGlassConfig) {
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
            Handler handler = this.glHandler;
            if (handler != null) {
                handler.post(this.drawRunnable);
            }
        }

        void requestResize(int i, int i2, int i3, int i4) {
            this.renderer.setCapSize(i, i2);
            this.renderer.setViewSize(i3, i4);
            this.resizeReq.set(true);
        }

        void requestExit() {
            interrupt();
            try {
                Looper myLooper = Looper.myLooper();
                if (myLooper != null) {
                    myLooper.quitSafely();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        private void startVsync() {
            this.choreographer.postFrameCallback(this.cb);
        }

        @Override // java.lang.Thread, java.lang.Runnable
        public void run() {
            Looper.prepare();
            Process.setThreadPriority(-4);
            this.glHandler = new Handler(Looper.myLooper());
            this.drawHandler = new Handler(Looper.myLooper(), new Handler.Callback() { // from class: com.wiisoft.liquidglass.FallbackPipelineTexture$RenderThread$$ExternalSyntheticLambda0
                @Override // android.os.Handler.Callback
                public final boolean handleMessage(Message message) {
                    boolean lambda$run$1;
                    lambda$run$1 = FallbackPipelineTexture.RenderThread.this.lambda$run$1(message);
                    return lambda$run$1;
                }
            });
            waitForSurface();
            initEglAndGl();
            this.surfaceTex.setDefaultBufferSize(this.renderer.viewW, this.renderer.viewH);
            AtomicBoolean atomicBoolean = new AtomicBoolean(false);
            startVsync();
            Looper.loop();
            atomicBoolean.set(true);
            cleanup();
        }

        /* JADX INFO: Access modifiers changed from: private */
        public /* synthetic */ boolean lambda$run$1(Message message) {
            FallbackPipelineBase.Task task;
            if (message.what != 1) {
                return false;
            }
            long uptimeMillis = SystemClock.uptimeMillis();
            boolean z = uptimeMillis - this.lastCaptureTs > ((long) this.renderThreadConfig.getPC_CAPTURE_INTERVAL_MS());
            if (FallbackPipelineTexture.this.pixelCopy && z) {
                FallbackPipelineTexture.this.captureWithPixelCopy();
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
                this.currentTexIdx = task.idx;
                this.uploadsInWindow++;
                this.firstFrameReady = true;
            }
            if (this.firstFrameReady) {
                this.renderer.drawLiquidGlass(this.currentTexIdx);
                this.egl.eglSwapBuffers(this.dpy, this.surf);
                this.drawsInWindow++;
                long uptimeMillis2 = SystemClock.uptimeMillis();
                if (this.fpsWindowStartMs == 0) {
                    this.fpsWindowStartMs = uptimeMillis2;
                }
                long j = this.fpsWindowStartMs;
                if (uptimeMillis2 - j >= 1000) {
                    Log.d("LiquidGlass", String.format("FPS  draw=%.1f  upload=%.1f", Float.valueOf((this.drawsInWindow * 1000.0f) / ((float) (uptimeMillis2 - j))), Float.valueOf((this.uploadsInWindow * 1000.0f) / ((float) (uptimeMillis2 - j)))));
                    this.fpsWindowStartMs = uptimeMillis2;
                    this.drawsInWindow = 0;
                    this.uploadsInWindow = 0;
                }
            }
            this.choreographer.postFrameCallback(this.cb);
            return true;
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int i, int i2) {
            this.surfaceTex = surfaceTexture;
            this.renderer.setViewSize(i, i2);
            synchronized (this) {
                notify();
            }
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int i, int i2) {
            requestResize(this.renderer.capW, this.renderer.capH, i, i2);
        }

        @Override // android.view.TextureView.SurfaceTextureListener
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
            requestExit();
            return true;
        }

        private void waitForSurface() {
            synchronized (this) {
                while (this.surfaceTex == null && !isInterrupted()) {
                    try {
                        wait();
                    } catch (InterruptedException unused) {
                    }
                }
            }
        }

        private void initEglAndGl() {
            try {
                EGL10 egl10 = (EGL10) EGLContext.getEGL();
                this.egl = egl10;
                EGLDisplay eglGetDisplay = egl10.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
                this.dpy = eglGetDisplay;
                this.egl.eglInitialize(eglGetDisplay, null);
                EGLConfig[] eGLConfigArr = new EGLConfig[1];
                this.egl.eglChooseConfig(this.dpy, new int[]{12352, 4, 12324, 8, 12323, 8, 12322, 8, 12321, 8, 12344}, eGLConfigArr, 1, new int[1]);
                this.ctx = this.egl.eglCreateContext(this.dpy, eGLConfigArr[0], EGL10.EGL_NO_CONTEXT, new int[]{12440, 2, 12344});
                EGLSurface eglCreateWindowSurface = this.egl.eglCreateWindowSurface(this.dpy, eGLConfigArr[0], this.surfaceTex, null);
                this.surf = eglCreateWindowSurface;
                this.egl.eglMakeCurrent(this.dpy, eglCreateWindowSurface, eglCreateWindowSurface, this.ctx);
                this.renderer.onSurfaceCreate();
            } catch (Exception e) {
                Log.i("TAG1", "initEglAndGl error: " + e.getMessage());
            }
        }

        private void cleanup() {
            this.renderer.deleteGlResources();
            EGL10 egl10 = this.egl;
            if (egl10 != null) {
                egl10.eglMakeCurrent(this.dpy, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                this.egl.eglDestroySurface(this.dpy, this.surf);
                this.egl.eglDestroyContext(this.dpy, this.ctx);
                this.egl.eglTerminate(this.dpy);
            }
        }
    }
}
