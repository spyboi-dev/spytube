package com.wiisoft.liquidglass;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;

/* loaded from: classes.dex */
public final class AGSLPipeline implements Pipeline {
    private LiquidGlassConfig config;
    private final View host;
    private final View target;
    private final int[] tp = new int[2];
    private final int[] hp = new int[2];
    private final RenderNode node = new RenderNode("LiquidGlassNode");
    private final RuntimeShader refractionShader = new RuntimeShader("uniform shader image;\nuniform float2 size;\nuniform float cornerRadius;\nuniform float refractionHeight;\nuniform float refractionAmount;\nuniform float eccentricFactor;\nconst half3 rgbToY = half3(0.2126, 0.7152, 0.0722);\nfloat luma(half4 color) {\n    return dot(toLinearSrgb(color.rgb), rgbToY);\n}\nfloat sdRectangle(float2 coord, float2 halfSize) {\n    float2 d = abs(coord) - halfSize;\n    float outside = length(max(d, 0.0));\n    float inside = min(max(d.x, d.y), 0.0);\n    return outside + inside;\n}\nfloat sdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    return sdRectangle(coord, inner) - r;\n}\nfloat2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    float2 cornerCoord = abs(coord) - inner;\n    if (cornerCoord.x >= 0.0 && cornerCoord.y >= 0.0) {\n        return sign(coord) * normalize(cornerCoord);\n    } else {\n        return sign(coord) * ((-cornerCoord.x < -cornerCoord.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));\n    }\n}\nfloat circleMap(float x) {\n    return 1.0 - sqrt(1.0 - x * x);\n}\nhalf4 refractionColor(float2 coord, float2 size, float cornerRadius, float eccentricFactor, float height, float amount) {\n    float2 halfSize = size * 0.5;\n    float2 centeredCoord = coord - halfSize;\n    float sd = sdRoundedRectangle(centeredCoord, halfSize, cornerRadius);\n    sd = min(sd, 0.0);\n    if (sd <= 0.0 && -sd <= height) {\n        float maxGradRadius = max(min(halfSize.x, halfSize.y), cornerRadius);\n        float gradRadius = min(cornerRadius * 1.5, maxGradRadius);\n        float2 normal = gradSdRoundedRectangle(centeredCoord, halfSize, gradRadius);\n        float refractedDistance = circleMap(1.0 - -sd / height) * amount;\n        float2 refractedDirection = normalize(normal + eccentricFactor * normalize(centeredCoord));\n        float2 refractedCoord = coord + refractedDistance * refractedDirection;\n        if (refractedCoord.x < 0.0 || refractedCoord.x >= size.x || refractedCoord.y < 0.0 || refractedCoord.y >= size.y) {\n            return half4(0.0, 0.0, 0.0, 1.0);\n        }\n        return image.eval(refractedCoord);\n    } else {\n        return image.eval(coord);\n    }\n}\nhalf4 main(float2 coord) {\n    half4 color = refractionColor(coord, size, cornerRadius, eccentricFactor, refractionHeight, refractionAmount);\n    return color;\n}\n");
    private final RuntimeShader materialShader = new RuntimeShader("uniform shader image;\nuniform float contrast;\nuniform float whitePoint;\nuniform float chromaMultiplier;\nconst half3 rgbToY = half3(0.2126, 0.7152, 0.0722);\nfloat luma(half4 color) {\n    return dot(toLinearSrgb(color.rgb), rgbToY);\n}\nhalf4 saturateColor(half4 color, float amount) {\n    half3 lin = toLinearSrgb(color.rgb);\n    float y = dot(lin, rgbToY);\n    half3 gray = half3(y);\n    half3 sat = fromLinearSrgb(mix(gray, lin, amount));\n    return half4(sat, color.a);\n}\nhalf4 main(float2 coord) {\n    half4 color = image.eval(coord);\n    color = saturateColor(color, chromaMultiplier);\n    float3 target = (whitePoint > 0.0) ? float3(1.0) : float3(0.0);\n    color.rgb = mix(color.rgb, target, abs(whitePoint));\n    color.rgb = (color.rgb - 0.5) * (1.0 + contrast) + 0.5;\n    return color;\n}\n");

    @Override // com.wiisoft.liquidglass.Pipeline
    public void dispose() {
    }

    public AGSLPipeline(View view, View view2, LiquidGlassConfig liquidGlassConfig) {
        this.host = view;
        this.target = view2;
        this.config = liquidGlassConfig;
        applyRenderEffect();
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void onSizeChanged(int i, int i2) {
        this.node.setPosition(0, 0, i, i2);
        record();
        applyRenderEffect(i, i2);
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void onPreDraw() {
        record();
    }

    private void record() {
        int width = this.target.getWidth();
        int height = this.target.getHeight();
        if (width == 0 || height == 0) {
            return;
        }
        RecordingCanvas beginRecording = this.node.beginRecording(width, height);
        this.target.getLocationInWindow(this.tp);
        this.host.getLocationInWindow(this.hp);
        int i = this.hp[0];
        int[] iArr = this.tp;
        beginRecording.translate(-(i - iArr[0]), -(this.hp[1] - iArr[1]));
        this.target.draw(beginRecording);
        this.node.endRecording();
    }

    @Override // com.wiisoft.liquidglass.Pipeline
    public void draw(Canvas canvas) {
        canvas.drawRenderNode(this.node);
    }

    private void applyRenderEffect() {
        applyRenderEffect(this.config.getWIDTH(), this.config.getHEIGHT());
    }

    private void applyRenderEffect(int i, int i2) {
        int width = this.target.getWidth();
        int height = this.target.getHeight();
        if (width == 0 || height == 0) {
            return;
        }
        float[] fArr = {i, i2};
        RenderEffect createBlurEffect = RenderEffect.createBlurEffect(this.config.getSIGMA(), this.config.getSIGMA(), Shader.TileMode.CLAMP);
        this.refractionShader.setFloatUniform("size", fArr);
        this.refractionShader.setFloatUniform("cornerRadius", this.config.getCORNER_RADIUS_PX());
        this.refractionShader.setFloatUniform("eccentricFactor", this.config.getECCENTRIC_FACTOR());
        this.refractionShader.setFloatUniform("refractionHeight", this.config.getREFRACTION_HEIGHT_PX());
        this.refractionShader.setFloatUniform("refractionAmount", this.config.getREFRACTION_AMOUNT_PX());
        RenderEffect createChainEffect = RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(this.refractionShader, "image"), createBlurEffect);
        this.materialShader.setFloatUniform("contrast", this.config.getCONTRAST());
        this.materialShader.setFloatUniform("whitePoint", this.config.getWHITE_POINT());
        this.materialShader.setFloatUniform("chromaMultiplier", this.config.getCHROMA_MULTIPLIER());
        this.node.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(this.materialShader, "image"), createChainEffect));
        this.host.invalidate();
    }
}
