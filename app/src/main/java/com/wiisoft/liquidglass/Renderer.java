package com.wiisoft.liquidglass;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/* loaded from: classes.dex */
public class Renderer {
    private static final int PBO_COUNT = 2;
    private int aLiquidPos;
    private int aLiquidTex;
    private int aQuadPos;
    private int aQuadTex;
    int capH;
    int capW;
    private final LiquidGlassConfig config;
    private int locKawaseInv;
    private int progKawase;
    private int progLiquid;
    private int uCapScale;
    private int uChroma;
    private int uContrast;
    private int uCornerRadius;
    private int uEccentricFactor;
    private int uHalfSize;
    private int uInner;
    private int uRefractionAmount;
    private int uRefractionHeight;
    private int uSize;
    private int uTexKawase;
    private int uTexLiquid;
    private int uViewHalf;
    private int uViewInner;
    private int uViewSize;
    private int uWhitePoint;
    private int vboQuad;
    int viewH;
    int viewW;
    private final int[] texPingPong = new int[2];
    private final int[] fboPingPong = new int[2];
    private final boolean[] texInit = new boolean[2];
    private final List<Integer> levelTex = new ArrayList();
    private final List<Integer> levelFbo = new ArrayList();
    private final List<Integer> levelW = new ArrayList();
    private final List<Integer> levelH = new ArrayList();
    private final int[] pboIds = new int[2];
    float sigmaInUse = -1.0f;
    private int pboIdx = 0;
    private boolean usePbo = false;

    /* JADX INFO: Access modifiers changed from: package-private */
    public Renderer(LiquidGlassConfig liquidGlassConfig) {
        this.config = liquidGlassConfig;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void setCapSize(int i, int i2) {
        this.capW = i;
        this.capH = i2;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void setViewSize(int i, int i2) {
        this.viewW = i;
        this.viewH = i2;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void onSurfaceCreate() {
        String glGetString;
        this.vboQuad = LiquidShaders.createQuadVbo();
        this.progKawase = LiquidShaders.buildKawaseProgram();
        this.progLiquid = LiquidShaders.buildLiquidProgram();
        this.aQuadPos = GLES20.glGetAttribLocation(this.progKawase, "a_Position");
        this.aQuadTex = GLES20.glGetAttribLocation(this.progKawase, "a_TexCoord");
        this.uTexKawase = GLES20.glGetUniformLocation(this.progKawase, "u_Texture");
        this.locKawaseInv = GLES20.glGetUniformLocation(this.progKawase, "uInvSrcRes");
        this.aLiquidPos = GLES20.glGetAttribLocation(this.progLiquid, "a_Position");
        this.aLiquidTex = GLES20.glGetAttribLocation(this.progLiquid, "a_TexCoord");
        this.uTexLiquid = GLES20.glGetUniformLocation(this.progLiquid, "u_Texture");
        this.uSize = GLES20.glGetUniformLocation(this.progLiquid, "uSize");
        this.uHalfSize = GLES20.glGetUniformLocation(this.progLiquid, "uHalfSize");
        this.uInner = GLES20.glGetUniformLocation(this.progLiquid, "uInner");
        this.uViewSize = GLES20.glGetUniformLocation(this.progLiquid, "uViewSize");
        this.uViewHalf = GLES20.glGetUniformLocation(this.progLiquid, "uViewHalf");
        this.uViewInner = GLES20.glGetUniformLocation(this.progLiquid, "uViewInner");
        this.uCapScale = GLES20.glGetUniformLocation(this.progLiquid, "uCapScale");
        this.uCornerRadius = GLES20.glGetUniformLocation(this.progLiquid, "uCornerRadius");
        this.uEccentricFactor = GLES20.glGetUniformLocation(this.progLiquid, "uEccentricFactor");
        this.uRefractionHeight = GLES20.glGetUniformLocation(this.progLiquid, "uRefractionHeight");
        this.uRefractionAmount = GLES20.glGetUniformLocation(this.progLiquid, "uRefractionAmount");
        this.uContrast = GLES20.glGetUniformLocation(this.progLiquid, "uContrast");
        this.uWhitePoint = GLES20.glGetUniformLocation(this.progLiquid, "uWhitePoint");
        this.uChroma = GLES20.glGetUniformLocation(this.progLiquid, "uChroma");
        if (this.config.isCAN_USE_PBO() && (glGetString = GLES20.glGetString(7938)) != null && glGetString.contains("OpenGL ES 3.")) {
            this.usePbo = true;
            GLES30.glGenBuffers(2, this.pboIds, 0);
        }
        recreateGlResources();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void recreateGlResources() {
        deleteGlResources();
        if (this.capW == 0 || this.capH == 0) {
            return;
        }
        GLES20.glGenTextures(2, this.texPingPong, 0);
        GLES20.glGenFramebuffers(2, this.fboPingPong, 0);
        for (int i = 0; i < 2; i++) {
            LiquidShaders.allocTexture(this.config, this.texPingPong[i], this.capW, this.capH);
            GLES20.glBindFramebuffer(36160, this.fboPingPong[i]);
            GLES20.glFramebufferTexture2D(36160, 36064, 3553, this.texPingPong[i], 0);
        }
        this.levelTex.clear();
        this.levelFbo.clear();
        this.levelW.clear();
        this.levelH.clear();
        int i2 = this.capW;
        int i3 = this.capH;
        while (i2 > this.capW / this.config.getMIN_SCALE_DENOM() && i3 > this.capH / this.config.getMIN_SCALE_DENOM() && this.levelTex.size() < this.config.getMAX_LEVELS()) {
            i2 = Math.max(1, i2 / 2);
            i3 = Math.max(1, i3 / 2);
            int[] iArr = new int[1];
            int[] iArr2 = new int[1];
            GLES20.glGenTextures(1, iArr, 0);
            LiquidShaders.allocTexture(this.config, iArr[0], i2, i3);
            GLES20.glGenFramebuffers(1, iArr2, 0);
            GLES20.glBindFramebuffer(36160, iArr2[0]);
            GLES20.glFramebufferTexture2D(36160, 36064, 3553, iArr[0], 0);
            this.levelTex.add(Integer.valueOf(iArr[0]));
            this.levelFbo.add(Integer.valueOf(iArr2[0]));
            this.levelW.add(Integer.valueOf(i2));
            this.levelH.add(Integer.valueOf(i3));
        }
        GLES20.glBindFramebuffer(36160, 0);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void deleteGlResources() {
        if (this.usePbo) {
            GLES30.glDeleteBuffers(2, this.pboIds, 0);
        }
        int[] iArr = this.texPingPong;
        if (iArr[0] != 0) {
            GLES20.glDeleteTextures(2, iArr, 0);
        }
        int[] iArr2 = this.fboPingPong;
        if (iArr2[0] != 0) {
            GLES20.glDeleteFramebuffers(2, iArr2, 0);
        }
        Iterator<Integer> it = this.levelTex.iterator();
        while (it.hasNext()) {
            GLES20.glDeleteTextures(1, new int[]{it.next().intValue()}, 0);
        }
        Iterator<Integer> it2 = this.levelFbo.iterator();
        while (it2.hasNext()) {
            GLES20.glDeleteFramebuffers(1, new int[]{it2.next().intValue()}, 0);
        }
        this.levelTex.clear();
        this.levelFbo.clear();
        this.levelW.clear();
        this.levelH.clear();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void uploadToTexture(int i, Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }
        GLES20.glBindTexture(3553, this.texPingPong[i]);
        if (this.config.isUSE_BITMAP_565()) {
            GLES20.glPixelStorei(3317, 2);
        }
        if (!this.texInit[i]) {
            if (this.config.isUSE_BITMAP_565()) {
                ByteBuffer order = ByteBuffer.allocateDirect(bitmap.getByteCount()).order(ByteOrder.nativeOrder());
                bitmap.copyPixelsToBuffer(order);
                order.position(0);
                GLES20.glTexImage2D(3553, 0, 6407, this.capW, this.capH, 0, 6407, 33635, order);
            } else {
                GLUtils.texImage2D(3553, 0, bitmap, 0);
            }
            this.texInit[i] = true;
            return;
        }
        if (this.usePbo) {
            try {
                int i2 = this.pboIds[this.pboIdx];
                int byteCount = this.config.isUSE_BITMAP_565() ? this.capH * this.capW * 2 : bitmap.getByteCount();
                GLES30.glBindBuffer(35052, i2);
                GLES30.glBufferData(35052, byteCount, null, 35042);
                bitmap.copyPixelsToBuffer((ByteBuffer) GLES30.glMapBufferRange(35052, 0, byteCount, 10));
                GLES30.glUnmapBuffer(35052);
                GLES30.glTexSubImage2D(3553, 0, 0, 0, this.capW, this.capH, this.config.isUSE_BITMAP_565() ? 6407 : 6408, this.config.isUSE_BITMAP_565() ? 33635 : 5121, null);
                GLES30.glBindBuffer(35052, 0);
                this.pboIdx = (this.pboIdx + 1) % 2;
                return;
            } catch (Exception e) {
                e.printStackTrace();
                return;
            }
        }
        if (this.config.isUSE_BITMAP_565()) {
            ByteBuffer order2 = ByteBuffer.allocateDirect(bitmap.getByteCount()).order(ByteOrder.nativeOrder());
            bitmap.copyPixelsToBuffer(order2);
            order2.position(0);
            GLES20.glTexSubImage2D(3553, 0, 0, 0, this.capW, this.capH, 6407, 33635, order2);
            return;
        }
        GLUtils.texSubImage2D(3553, 0, 0, 0, bitmap);
    }

    int dualKawaseBlur(int i, int i2) {
        GLES20.glUseProgram(this.progKawase);
        int i3 = this.capW;
        int i4 = this.capH;
        for (int i5 = 0; i5 < this.levelTex.size(); i5++) {
            GLES20.glBindFramebuffer(36160, this.levelFbo.get(i5).intValue());
            GLES20.glViewport(0, 0, this.levelW.get(i5).intValue(), this.levelH.get(i5).intValue());
            GLES20.glUniform2f(this.locKawaseInv, 1.0f / i3, 1.0f / i4);
            drawQuadKawase(i);
            i = this.levelTex.get(i5).intValue();
            i3 = this.levelW.get(i5).intValue();
            i4 = this.levelH.get(i5).intValue();
        }
        int size = this.levelTex.size() - 2;
        while (size >= 0) {
            int intValue = size == 0 ? this.texPingPong[i2] : this.levelTex.get(size).intValue();
            int intValue2 = size == 0 ? this.fboPingPong[i2] : this.levelFbo.get(size).intValue();
            int intValue3 = size == 0 ? this.capW : this.levelW.get(size).intValue();
            int intValue4 = size == 0 ? this.capH : this.levelH.get(size).intValue();
            GLES20.glBindFramebuffer(36160, intValue2);
            GLES20.glViewport(0, 0, intValue3, intValue4);
            GLES20.glUniform2f(this.locKawaseInv, 1.0f / intValue3, 1.0f / intValue4);
            drawQuadKawase(i);
            size--;
            i = intValue;
        }
        GLES20.glBindFramebuffer(36160, 0);
        return this.texPingPong[i2];
    }

    void drawQuadKawase(int i) {
        GLES20.glBindBuffer(34962, this.vboQuad);
        GLES20.glEnableVertexAttribArray(this.aQuadPos);
        GLES20.glEnableVertexAttribArray(this.aQuadTex);
        GLES20.glVertexAttribPointer(this.aQuadPos, 2, 5126, false, 16, 0);
        GLES20.glVertexAttribPointer(this.aQuadTex, 2, 5126, false, 16, 8);
        GLES20.glActiveTexture(33984);
        GLES20.glBindTexture(3553, i);
        GLES20.glUniform1i(this.uTexKawase, 0);
        GLES20.glDrawArrays(5, 0, 4);
        GLES20.glDisableVertexAttribArray(this.aQuadPos);
        GLES20.glDisableVertexAttribArray(this.aQuadTex);
        GLES20.glBindBuffer(34962, 0);
    }

    void drawLiquid(int i) {
        GLES20.glUseProgram(this.progLiquid);
        GLES20.glBindBuffer(34962, this.vboQuad);
        GLES20.glEnableVertexAttribArray(this.aLiquidPos);
        GLES20.glEnableVertexAttribArray(this.aLiquidTex);
        GLES20.glVertexAttribPointer(this.aLiquidPos, 2, 5126, false, 16, 0);
        GLES20.glVertexAttribPointer(this.aLiquidTex, 2, 5126, false, 16, 8);
        GLES20.glActiveTexture(33984);
        GLES20.glBindTexture(3553, i);
        GLES20.glUniform1i(this.uTexLiquid, 0);
        GLES20.glUniform2f(this.uSize, this.capW, this.capH);
        GLES20.glUniform2f(this.uHalfSize, this.capW / 2.0f, this.capH / 2.0f);
        GLES20.glUniform2f(this.uInner, (this.capW / 2.0f) - this.config.getCORNER_RADIUS_PX(), (this.capH / 2.0f) - this.config.getCORNER_RADIUS_PX());
        float f = this.viewW;
        float f2 = this.viewH;
        float f3 = this.capW / f;
        float f4 = this.capH / f2;
        GLES20.glUniform2f(this.uViewSize, f, f2);
        float f5 = f * 0.5f;
        float f6 = f2 * 0.5f;
        GLES20.glUniform2f(this.uViewHalf, f5, f6);
        GLES20.glUniform2f(this.uViewInner, f5 - this.config.getCORNER_RADIUS_PX(), f6 - this.config.getCORNER_RADIUS_PX());
        GLES20.glUniform2f(this.uCapScale, f3, f4);
        GLES20.glUniform1f(this.uCornerRadius, this.config.getCORNER_RADIUS_PX());
        GLES20.glUniform1f(this.uEccentricFactor, this.config.getECCENTRIC_FACTOR());
        GLES20.glUniform1f(this.uRefractionHeight, this.config.getREFRACTION_HEIGHT_PX());
        GLES20.glUniform1f(this.uRefractionAmount, this.config.getREFRACTION_AMOUNT_PX());
        GLES20.glUniform1f(this.uContrast, this.config.getCONTRAST());
        GLES20.glUniform1f(this.uWhitePoint, this.config.getWHITE_POINT());
        GLES20.glUniform1f(this.uChroma, this.config.getCHROMA_MULTIPLIER());
        GLES20.glDrawArrays(5, 0, 4);
        GLES20.glDisableVertexAttribArray(this.aLiquidPos);
        GLES20.glDisableVertexAttribArray(this.aLiquidTex);
        GLES20.glBindBuffer(34962, 0);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void chooseLevelsForSigma(float f) {
        int min = Math.min(this.config.getMAX_LEVELS(), f < 10.0f ? 3 : f < 25.0f ? 4 : f < 45.0f ? 5 : 6);
        while (this.levelTex.size() > min) {
            int size = this.levelTex.size() - 1;
            GLES20.glDeleteTextures(1, new int[]{this.levelTex.remove(size).intValue()}, 0);
            GLES20.glDeleteFramebuffers(1, new int[]{this.levelFbo.remove(size).intValue()}, 0);
            this.levelW.remove(size);
            this.levelH.remove(size);
        }
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public void drawLiquidGlass(int i) {
        int i2;
        if (this.sigmaInUse >= this.config.getMIN_SIGMA_TO_BLUR()) {
            i2 = dualKawaseBlur(this.texPingPong[i], i ^ 1);
        } else {
            i2 = this.texPingPong[i];
        }
        GLES20.glBindFramebuffer(36160, 0);
        GLES20.glViewport(0, 0, this.viewW, this.viewH);
        GLES20.glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
        GLES20.glClear(16384);
        drawLiquid(i2);
    }
}
