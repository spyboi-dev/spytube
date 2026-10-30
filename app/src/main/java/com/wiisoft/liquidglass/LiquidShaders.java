package com.wiisoft.liquidglass;

import android.opengl.GLES20;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/* loaded from: classes.dex */
public class LiquidShaders {
    static final String material = "uniform shader image;\nuniform float contrast;\nuniform float whitePoint;\nuniform float chromaMultiplier;\nconst half3 rgbToY = half3(0.2126, 0.7152, 0.0722);\nfloat luma(half4 color) {\n    return dot(toLinearSrgb(color.rgb), rgbToY);\n}\nhalf4 saturateColor(half4 color, float amount) {\n    half3 lin = toLinearSrgb(color.rgb);\n    float y = dot(lin, rgbToY);\n    half3 gray = half3(y);\n    half3 sat = fromLinearSrgb(mix(gray, lin, amount));\n    return half4(sat, color.a);\n}\nhalf4 main(float2 coord) {\n    half4 color = image.eval(coord);\n    color = saturateColor(color, chromaMultiplier);\n    float3 target = (whitePoint > 0.0) ? float3(1.0) : float3(0.0);\n    color.rgb = mix(color.rgb, target, abs(whitePoint));\n    color.rgb = (color.rgb - 0.5) * (1.0 + contrast) + 0.5;\n    return color;\n}\n";
    static final String refraction = "uniform shader image;\nuniform float2 size;\nuniform float cornerRadius;\nuniform float refractionHeight;\nuniform float refractionAmount;\nuniform float eccentricFactor;\nconst half3 rgbToY = half3(0.2126, 0.7152, 0.0722);\nfloat luma(half4 color) {\n    return dot(toLinearSrgb(color.rgb), rgbToY);\n}\nfloat sdRectangle(float2 coord, float2 halfSize) {\n    float2 d = abs(coord) - halfSize;\n    float outside = length(max(d, 0.0));\n    float inside = min(max(d.x, d.y), 0.0);\n    return outside + inside;\n}\nfloat sdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    return sdRectangle(coord, inner) - r;\n}\nfloat2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    float2 cornerCoord = abs(coord) - inner;\n    if (cornerCoord.x >= 0.0 && cornerCoord.y >= 0.0) {\n        return sign(coord) * normalize(cornerCoord);\n    } else {\n        return sign(coord) * ((-cornerCoord.x < -cornerCoord.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));\n    }\n}\nfloat circleMap(float x) {\n    return 1.0 - sqrt(1.0 - x * x);\n}\nhalf4 refractionColor(float2 coord, float2 size, float cornerRadius, float eccentricFactor, float height, float amount) {\n    float2 halfSize = size * 0.5;\n    float2 centeredCoord = coord - halfSize;\n    float sd = sdRoundedRectangle(centeredCoord, halfSize, cornerRadius);\n    sd = min(sd, 0.0);\n    if (sd <= 0.0 && -sd <= height) {\n        float maxGradRadius = max(min(halfSize.x, halfSize.y), cornerRadius);\n        float gradRadius = min(cornerRadius * 1.5, maxGradRadius);\n        float2 normal = gradSdRoundedRectangle(centeredCoord, halfSize, gradRadius);\n        float refractedDistance = circleMap(1.0 - -sd / height) * amount;\n        float2 refractedDirection = normalize(normal + eccentricFactor * normalize(centeredCoord));\n        float2 refractedCoord = coord + refractedDistance * refractedDirection;\n        if (refractedCoord.x < 0.0 || refractedCoord.x >= size.x || refractedCoord.y < 0.0 || refractedCoord.y >= size.y) {\n            return half4(0.0, 0.0, 0.0, 1.0);\n        }\n        return image.eval(refractedCoord);\n    } else {\n        return image.eval(coord);\n    }\n}\nhalf4 main(float2 coord) {\n    half4 color = refractionColor(coord, size, cornerRadius, eccentricFactor, refractionHeight, refractionAmount);\n    return color;\n}\n";
    private static final String refractionFn = "half4 refractionColor(float2 coord, float2 size, float cornerRadius, float eccentricFactor, float height, float amount) {\n    float2 halfSize = size * 0.5;\n    float2 centeredCoord = coord - halfSize;\n    float sd = sdRoundedRectangle(centeredCoord, halfSize, cornerRadius);\n    sd = min(sd, 0.0);\n    if (sd <= 0.0 && -sd <= height) {\n        float maxGradRadius = max(min(halfSize.x, halfSize.y), cornerRadius);\n        float gradRadius = min(cornerRadius * 1.5, maxGradRadius);\n        float2 normal = gradSdRoundedRectangle(centeredCoord, halfSize, gradRadius);\n        float refractedDistance = circleMap(1.0 - -sd / height) * amount;\n        float2 refractedDirection = normalize(normal + eccentricFactor * normalize(centeredCoord));\n        float2 refractedCoord = coord + refractedDistance * refractedDirection;\n        if (refractedCoord.x < 0.0 || refractedCoord.x >= size.x || refractedCoord.y < 0.0 || refractedCoord.y >= size.y) {\n            return half4(0.0, 0.0, 0.0, 1.0);\n        }\n        return image.eval(refractedCoord);\n    } else {\n        return image.eval(coord);\n    }\n}\n";
    private static final String rgbToY = "const half3 rgbToY = half3(0.2126, 0.7152, 0.0722);\nfloat luma(half4 color) {\n    return dot(toLinearSrgb(color.rgb), rgbToY);\n}\n";
    private static final String sdUtils = "float sdRectangle(float2 coord, float2 halfSize) {\n    float2 d = abs(coord) - halfSize;\n    float outside = length(max(d, 0.0));\n    float inside = min(max(d.x, d.y), 0.0);\n    return outside + inside;\n}\nfloat sdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    return sdRectangle(coord, inner) - r;\n}\nfloat2 gradSdRoundedRectangle(float2 coord, float2 halfSize, float r) {\n    float2 inner = halfSize - float2(r);\n    float2 cornerCoord = abs(coord) - inner;\n    if (cornerCoord.x >= 0.0 && cornerCoord.y >= 0.0) {\n        return sign(coord) * normalize(cornerCoord);\n    } else {\n        return sign(coord) * ((-cornerCoord.x < -cornerCoord.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));\n    }\n}\nfloat circleMap(float x) {\n    return 1.0 - sqrt(1.0 - x * x);\n}\n";

    /* JADX INFO: Access modifiers changed from: package-private */
    public static int buildKawaseProgram() {
        return linkProgram("attribute vec4 a_Position;\nattribute vec2 a_TexCoord;\nvarying   vec2 v_T;\nvoid main() {\n    gl_Position = a_Position;\n    v_T = a_TexCoord;\n}", "precision mediump float;\nuniform sampler2D u_Texture;\nuniform vec2 uInvSrcRes;\nvarying vec2 v_T;\nvec4 T(vec2 o) {\n    return texture2D(u_Texture, v_T + o * uInvSrcRes);\n}\nvoid main() {\n    gl_FragColor = 0.25 * (\n          T(vec2(-2.5, -1.5)) + T(vec2( 2.5, -1.5))\n        + T(vec2(-1.5,  2.5)) + T(vec2( 1.5,  2.5))\n    );\n}");
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static int buildLiquidProgram() {
        return linkProgram("attribute vec4 a_Position;\nattribute vec2 a_TexCoord;\nvarying   vec2 v_T;\nvoid main() {\n    gl_Position = a_Position;\n    v_T = vec2(a_TexCoord.x, 1.0 - a_TexCoord.y);\n}", "precision lowp float;\n\n/* ───── Uniforms ───── */\nuniform sampler2D u_Texture;\nuniform vec2  uSize;\nuniform vec2  uHalfSize;          // pre‑computed on CPU\nuniform vec2  uInner;             // pre‑computed on CPU\nuniform float uCornerRadius, uEccentricFactor,\n             uRefractionHeight, uRefractionAmount;\nuniform float uContrast,       uWhitePoint, uChroma;\nuniform vec2  uViewSize;\nuniform vec2  uViewHalf;\nuniform vec2  uViewInner;\nuniform vec2  uCapScale;\n/* ───── Varyings ───── */\nvarying vec2 v_T;\n\n/* ───── Helpers ───── */\nfloat sdRect(vec2 p, vec2 h) {\n    vec2 d = abs(p) - h;\n    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);\n}\n\nfloat sdRound(vec2 p) { return sdRect(p, uInner) - uCornerRadius; }\nfloat sdRoundView(vec2 p) { return sdRect(p, uViewInner) - uCornerRadius; }\nvec2  gradSdRoundView(vec2 p) {\n    vec2 q = abs(p) - uViewInner;\n    return (q.x >= 0. && q.y >= 0.)\n         ? sign(p) * normalize(q)\n         : sign(p) * ((-q.x < -q.y) ? vec2(1.,0.) : vec2(0.,1.));\n}\n\nvec2 gradSdRound(vec2 p) {\n    vec2 q = abs(p) - uInner;\n    return (q.x >= 0. && q.y >= 0.)\n         ? sign(p) * normalize(q)\n         : sign(p) * ((-q.x < -q.y) ? vec2(1.,0.) : vec2(0.,1.));\n}\n\n/* inline circle(): 1−sqrt(1−x²) */\nfloat circleInline(float x) { return 1.0 - sqrt(1.0 - x * x); }\n\n/* Refraction helper */\nvec4 refr(vec2 px) {\n    vec2  cp = px - uHalfSize;\n    float sd = min(sdRound(cp), 0.0);\n\n    if (sd <= 0. && -sd <= uRefractionHeight) {\n        float gr  = min(uCornerRadius * 1.5,\n                       max(max(uHalfSize.x, uHalfSize.y), uCornerRadius));\n        vec2 n    = gradSdRound(cp);\n        float dst = circleInline(1.0 - (-sd) / uRefractionHeight)\n                    * uRefractionAmount;\n        vec2 dir  = normalize(n + uEccentricFactor * normalize(cp));\n        vec2 rp   = px + dst * dir;\n\n        if (rp.x < 0. || rp.y < 0. || rp.x >= uSize.x || rp.y >= uSize.y)\n            return vec4(0.);\n\n        return texture2D(u_Texture, rp / uSize);\n    }\n    return texture2D(u_Texture, px / uSize);\n}\n\n/* ───── Main ───── */\nvoid main() {\n    vec2  pxV = v_T * uViewSize;\n    vec2  cpV = pxV - uViewHalf;\n    float sd = sdRoundView(cpV);\n\n    /* “Kill discard” – write transparent instead */\n    if (sd > 0.0) {\n        gl_FragColor = vec4(0.0);\n        return;\n    }\n\n    vec2  pxC = pxV * uCapScale;\n    vec4  c;\n    if (sd <= 0.0 && -sd <= uRefractionHeight) {\n        vec2 n   = gradSdRoundView(cpV);\n        float dst= circleInline(1.0 - (-sd) / uRefractionHeight) * uRefractionAmount;\n        vec2 dir = normalize(n + uEccentricFactor * normalize(cpV));\n        vec2 rpC = (pxV + dst * dir) * uCapScale;\n        if (rpC.x < 0. || rpC.y < 0. || rpC.x >= uSize.x || rpC.y >= uSize.y)\n            c = vec4(0.0);\n        else\n            c = texture2D(u_Texture, rpC / uSize);\n    } else {\n        c = texture2D(u_Texture, pxC / uSize);\n    }\n\n    /* ── Grade & contrast ──  (branchless) */\n    // Chrominance‑desat (still uses full luma)\n    const vec3 rgbToY = vec3(0.2126, 0.7152, 0.0722);\n    float y  = dot(c.rgb, rgbToY);\n    c.rgb = mix(vec3(y), c.rgb, uChroma);\n\n    // White‑point target   (vec3(0) if uWhitePoint<0, vec3(1) if ≥0)\n    float wpSel = step(0.0, uWhitePoint);      // 0 or 1\n    vec3  tgt   = vec3(wpSel);\n    c.rgb = mix(c.rgb, tgt, abs(uWhitePoint));\n\n    // Contrast\n    c.rgb = (c.rgb - 0.5) * (1.0 + uContrast) + 0.5;\n\n    gl_FragColor = c;\n}\n");
    }

    private static int linkProgram(String str, String str2) {
        int compile = compile(35633, str);
        int compile2 = compile(35632, str2);
        int glCreateProgram = GLES20.glCreateProgram();
        GLES20.glAttachShader(glCreateProgram, compile);
        GLES20.glAttachShader(glCreateProgram, compile2);
        GLES20.glLinkProgram(glCreateProgram);
        int[] iArr = new int[1];
        GLES20.glGetProgramiv(glCreateProgram, 35714, iArr, 0);
        if (iArr[0] != 0) {
            return glCreateProgram;
        }
        throw new RuntimeException("link error: " + GLES20.glGetProgramInfoLog(glCreateProgram));
    }

    private static int compile(int i, String str) {
        int glCreateShader = GLES20.glCreateShader(i);
        GLES20.glShaderSource(glCreateShader, str);
        GLES20.glCompileShader(glCreateShader);
        int[] iArr = new int[1];
        GLES20.glGetShaderiv(glCreateShader, 35713, iArr, 0);
        if (iArr[0] != 0) {
            return glCreateShader;
        }
        throw new RuntimeException("compile error: " + GLES20.glGetShaderInfoLog(glCreateShader));
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static int createQuadVbo() {
        FloatBuffer asFloatBuffer = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
        asFloatBuffer.put(new float[]{-1.0f, -1.0f, 0.0f, 0.0f, 1.0f, -1.0f, 1.0f, 0.0f, -1.0f, 1.0f, 0.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f}).position(0);
        int[] iArr = new int[1];
        GLES20.glGenBuffers(1, iArr, 0);
        GLES20.glBindBuffer(34962, iArr[0]);
        GLES20.glBufferData(34962, 64, asFloatBuffer, 35044);
        GLES20.glBindBuffer(34962, 0);
        return iArr[0];
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static void allocTexture(LiquidGlassConfig liquidGlassConfig, int i, int i2, int i3) {
        GLES20.glBindTexture(3553, i);
        int i4 = liquidGlassConfig.isUSE_BITMAP_565() ? 6407 : 6408;
        GLES20.glTexImage2D(3553, 0, i4, i2, i3, 0, i4, liquidGlassConfig.isUSE_BITMAP_565() ? 33635 : 5121, null);
        GLES20.glTexParameteri(3553, 10241, 9729);
        GLES20.glTexParameteri(3553, 10240, 9729);
        GLES20.glTexParameteri(3553, 10242, 33071);
        GLES20.glTexParameteri(3553, 10243, 33071);
    }
}
