package com.wiisoft.liquidglass;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;

/* loaded from: classes.dex */
public class LiquidGlassView extends FrameLayout {
    private LiquidGlassConfig config;
    int height;
    private boolean listenerAdded;
    private Pipeline pipeline;
    private final ViewTreeObserver.OnPreDrawListener preDrawListener;
    private View target;
    int width;

    /* JADX INFO: Access modifiers changed from: private */
    public /* synthetic */ boolean lambda$new$0() {
        Pipeline pipeline = this.pipeline;
        if (pipeline == null) {
            return true;
        }
        pipeline.onPreDraw();
        return true;
    }

    public LiquidGlassView(Context context) {
        super(context);
        this.preDrawListener = new ViewTreeObserver.OnPreDrawListener() { // from class: com.wiisoft.liquidglass.LiquidGlassView$$ExternalSyntheticLambda0
            @Override // android.view.ViewTreeObserver.OnPreDrawListener
            public final boolean onPreDraw() {
                boolean lambda$new$0;
                lambda$new$0 = LiquidGlassView.this.lambda$new$0();
                return lambda$new$0;
            }
        };
        this.listenerAdded = false;
    }

    public LiquidGlassView(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        this.preDrawListener = new ViewTreeObserver.OnPreDrawListener() { // from class: com.wiisoft.liquidglass.LiquidGlassView$$ExternalSyntheticLambda0
            @Override // android.view.ViewTreeObserver.OnPreDrawListener
            public final boolean onPreDraw() {
                boolean lambda$new$0;
                lambda$new$0 = LiquidGlassView.this.lambda$new$0();
                return lambda$new$0;
            }
        };
        this.listenerAdded = false;
        TypedArray obtainStyledAttributes = context.obtainStyledAttributes(attributeSet, R.styleable.LiquidGlassView);
        this.width = obtainStyledAttributes.getLayoutDimension(R.styleable.LiquidGlassView_android_layout_width, -2);
        this.height = obtainStyledAttributes.getLayoutDimension(R.styleable.LiquidGlassView_android_layout_height, -2);
        obtainStyledAttributes.recycle();
    }

    private void init() {
        setWillNotDraw(false);
        setLayerType(2, null);
        if (Build.VERSION.SDK_INT < 33 || getConfig().getCORNER_RADIUS_PX() <= 1.0f) {
            return;
        }
        setOutlineProvider(new ViewOutlineProvider() { // from class: com.wiisoft.liquidglass.LiquidGlassView.1
            @Override // android.view.ViewOutlineProvider
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), LiquidGlassView.this.getConfig().getCORNER_RADIUS_PX());
            }
        });
        setClipToOutline(true);
        invalidateOutline();
    }

    public void init(LiquidGlassConfig liquidGlassConfig, View view) {
        this.config = liquidGlassConfig;
        init();
        if (this.target != null) {
            removePreDrawListener();
        }
        this.target = view;
        if (Build.VERSION.SDK_INT >= 33) {
            this.pipeline = new AGSLPipeline(this, view, liquidGlassConfig);
        } else if (getConfig().isSURFACE_VIEW()) {
            this.pipeline = new FallbackPipelineSurface(this, view, getConfig(), getConfig().getSIGMA(), getConfig().getCAPTURE_SCALE(), getConfig().isPIXEL_COPY());
        } else {
            this.pipeline = new FallbackPipelineTexture(this, view, getConfig(), getConfig().getSIGMA(), getConfig().getCAPTURE_SCALE(), getConfig().isPIXEL_COPY());
        }
        addPreDrawListener();
        requestLayout();
        invalidate();
    }

    public LiquidGlassConfig getConfig() {
        return this.config;
    }

    public void setConfig(LiquidGlassConfig liquidGlassConfig) {
        this.config = liquidGlassConfig;
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        Pipeline pipeline = this.pipeline;
        if (pipeline != null) {
            pipeline.draw(canvas);
        }
    }

    @Override // android.view.View
    protected void onSizeChanged(int i, int i2, int i3, int i4) {
        Pipeline pipeline = this.pipeline;
        if (pipeline != null) {
            pipeline.onSizeChanged(i, i2);
        }
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        addPreDrawListener();
    }

    @Override // android.view.ViewGroup, android.view.View
    protected void onDetachedFromWindow() {
        removePreDrawListener();
        Pipeline pipeline = this.pipeline;
        if (pipeline != null) {
            pipeline.dispose();
        }
        super.onDetachedFromWindow();
    }

    private void addPreDrawListener() {
        View view = this.target;
        if (view == null || this.listenerAdded) {
            return;
        }
        view.getViewTreeObserver().addOnPreDrawListener(this.preDrawListener);
        this.listenerAdded = true;
    }

    private void removePreDrawListener() {
        View view = this.target;
        if (view == null || !this.listenerAdded) {
            return;
        }
        view.getViewTreeObserver().removeOnPreDrawListener(this.preDrawListener);
        this.listenerAdded = false;
    }

    public void refresh() {
        LiquidGlassConfig liquidGlassConfig = this.config;
        if (liquidGlassConfig == null) {
            return;
        }
        int height = liquidGlassConfig.getHEIGHT() - 1;
        ViewGroup.LayoutParams layoutParams = getLayoutParams();
        if (layoutParams != null) {
            layoutParams.height = height;
            setLayoutParams(layoutParams);
        }
        this.config.setHEIGHT(height);
        postDelayed(new Runnable() { // from class: com.wiisoft.liquidglass.LiquidGlassView.2
            @Override // java.lang.Runnable
            public void run() {
                if (LiquidGlassView.this.config == null) return;
                int height2 = LiquidGlassView.this.config.getHEIGHT() + 1;
                ViewGroup.LayoutParams layoutParams2 = LiquidGlassView.this.getLayoutParams();
                if (layoutParams2 != null) {
                    layoutParams2.height = height2;
                    LiquidGlassView.this.setLayoutParams(layoutParams2);
                }
                LiquidGlassView.this.config.setHEIGHT(height2);
            }
        }, 10L);
    }

    public void release() {
        Pipeline pipeline = this.pipeline;
        if (pipeline != null) {
            pipeline.dispose();
            this.pipeline = null;
        }
        removePreDrawListener();
        this.target = null;
    }
}
