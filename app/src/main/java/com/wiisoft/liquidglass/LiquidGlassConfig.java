package com.wiisoft.liquidglass;

import android.app.ActivityManager;
import android.content.Context;
import android.opengl.GLES20;
import android.os.Build;
import androidx.core.os.EnvironmentCompat;
import java.io.RandomAccessFile;

/* loaded from: classes.dex */
public class LiquidGlassConfig {
    public static volatile Tier DEVICE_TIER = Tier.MID;
    private static final int PERFORMANCE_CLASS_AVERAGE = 1;
    private static final int PERFORMANCE_CLASS_HIGH = 2;
    private static final int PERFORMANCE_CLASS_LOW = 0;
    private int WIDTH = 100;
    private int HEIGHT = 100;
    private int MAX_LEVELS = 6;
    private int MIN_SCALE_DENOM = 4;
    private float MIN_SIGMA_TO_BLUR = 5.0f;
    private float CAPTURE_SCALE = 0.5f;
    private boolean USE_BITMAP_565 = false;
    private int PC_CAPTURE_INTERVAL_MS = 8;
    private boolean CAN_USE_PBO = false;
    private boolean PIXEL_COPY = false;
    private boolean SURFACE_VIEW = false;
    private float CORNER_RADIUS_PX = 0.0f;
    private float ECCENTRIC_FACTOR = 1.0f;
    private float REFRACTION_HEIGHT_PX = 0.0f;
    private float REFRACTION_AMOUNT_PX = 0.0f;
    private float CONTRAST = 0.1f;
    private float WHITE_POINT = 0.05f;
    private float CHROMA_MULTIPLIER = 1.0f;
    private float SIGMA = 0.1f;

    /* loaded from: classes.dex */
    public enum Tier {
        HIGH,
        MID,
        LOW
    }

    public LiquidGlassConfig(Context context) {
        configure(context);
    }

    public void configure(Context context) {
        DEVICE_TIER = detectTier(context);
        int ordinal = DEVICE_TIER.ordinal();
        if (ordinal == 0) {
            this.MAX_LEVELS = 6;
            this.MIN_SCALE_DENOM = 4;
            this.MIN_SIGMA_TO_BLUR = 5.0f;
            this.CAPTURE_SCALE = 0.5f;
            this.USE_BITMAP_565 = false;
            this.PC_CAPTURE_INTERVAL_MS = 8;
            this.CAN_USE_PBO = true;
            this.PIXEL_COPY = false;
            this.SURFACE_VIEW = false;
        } else if (ordinal == 1) {
            this.MAX_LEVELS = 5;
            this.MIN_SCALE_DENOM = 4;
            this.MIN_SIGMA_TO_BLUR = 5.0f;
            this.CAPTURE_SCALE = 0.4f;
            this.USE_BITMAP_565 = false;
            this.PC_CAPTURE_INTERVAL_MS = 12;
            this.CAN_USE_PBO = true;
            this.PIXEL_COPY = false;
            this.SURFACE_VIEW = false;
        } else {
            this.MAX_LEVELS = 4;
            this.MIN_SCALE_DENOM = 4;
            this.MIN_SIGMA_TO_BLUR = 5.0f;
            this.CAPTURE_SCALE = 0.33f;
            this.USE_BITMAP_565 = false;
            this.PC_CAPTURE_INTERVAL_MS = 16;
            this.CAN_USE_PBO = false;
            this.PIXEL_COPY = false;
            this.SURFACE_VIEW = false;
        }
        this.CORNER_RADIUS_PX = AndroidUtilities.dp2px(context, 20.0f);
        this.ECCENTRIC_FACTOR = 1.0f;
        this.REFRACTION_HEIGHT_PX = AndroidUtilities.dp2px(context, 10.0f);
        this.REFRACTION_AMOUNT_PX = -AndroidUtilities.dp2px(context, 60.0f);
        this.CONTRAST = 0.1f;
        this.WHITE_POINT = 0.1f;
        this.CHROMA_MULTIPLIER = 1.0f;
        this.SIGMA = 5.0f;
    }

    private static Tier detectTier(Context context) {
        if (isEmulator()) {
            return Tier.HIGH;
        }
        ActivityManager activityManager = (ActivityManager) context.getSystemService("activity");
        if (activityManager != null && activityManager.isLowRamDevice()) {
            return Tier.LOW;
        }
        try {
            String glGetString = GLES20.glGetString(7937);
            if (glGetString != null) {
                if (glGetString.matches(".*(Adreno \\(TM\\) (7|6)\\d\\d|Mali-G7\\d|Immortalis).*")) {
                    return Tier.HIGH;
                }
                if (glGetString.matches(".*(Adreno \\(TM\\) 3\\d\\d|Mali-4\\d|PowerVR SGX).*")) {
                    return Tier.LOW;
                }
            }
        } catch (Exception unused) {
        }
        int scoreWithTelegramRules = scoreWithTelegramRules(context);
        if (scoreWithTelegramRules == 0) {
            return Tier.LOW;
        }
        if (scoreWithTelegramRules == 2) {
            return Tier.HIGH;
        }
        return Tier.MID;
    }

    private static boolean isEmulator() {
        return (Build.FINGERPRINT != null && (Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator") || Build.FINGERPRINT.contains("emu64") || Build.FINGERPRINT.startsWith(EnvironmentCompat.MEDIA_UNKNOWN))) || (Build.MODEL != null && Build.MODEL.contains("Emulator")) || ((Build.MODEL != null && Build.MODEL.contains("Android SDK built for")) || ((Build.MANUFACTURER != null && Build.MANUFACTURER.contains("Genymotion")) || ((Build.BRAND != null && Build.BRAND.startsWith("generic") && Build.DEVICE != null && Build.DEVICE.startsWith("generic")) || "google_sdk".equals(Build.PRODUCT))));
    }

    private static int scoreWithTelegramRules(Context context) {
        long j;
        int availableProcessors = Runtime.getRuntime().availableProcessors();
        ActivityManager activityManager = (ActivityManager) context.getSystemService("activity");
        int memoryClass = activityManager != null ? activityManager.getMemoryClass() : 128;
        int i = 0;
        int i2 = 0;
        for (int i3 = 0; i3 < availableProcessors; i3++) {
            try {
                RandomAccessFile randomAccessFile = new RandomAccessFile("/sys/devices/system/cpu/cpu" + i3 + "/cpufreq/cpuinfo_max_freq", "r");
                try {
                    String readLine = randomAccessFile.readLine();
                    if (readLine != null) {
                        i2 += Integer.parseInt(readLine.trim()) / 1000;
                        i++;
                    }
                    randomAccessFile.close();
                } catch (Throwable th) {
                    try {
                        randomAccessFile.close();
                    } catch (Throwable th2) {
                        th.addSuppressed(th2);
                    }
                    throw th;
                }
            } catch (Throwable unused) {
            }
        }
        int ceil = i == 0 ? -1 : (int) Math.ceil(i2 / i);
        try {
            ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
            activityManager.getMemoryInfo(memoryInfo);
            j = memoryInfo.totalMem;
        } catch (Throwable unused2) {
            j = -1;
        }
        if (availableProcessors <= 2 || memoryClass <= 100 || ((availableProcessors <= 4 && ceil != -1 && ceil <= 1250) || (j != -1 && j < 2147483648L))) {
            return 0;
        }
        if (availableProcessors < 8 || memoryClass <= 160) {
            return 1;
        }
        return (ceil == -1 || ceil > 2055) ? 2 : 1;
    }

    public boolean isCAN_USE_PBO() {
        return this.CAN_USE_PBO;
    }

    public void setCAN_USE_PBO(boolean z) {
        this.CAN_USE_PBO = z;
    }

    public float getCAPTURE_SCALE() {
        return this.CAPTURE_SCALE;
    }

    public void setCAPTURE_SCALE(float f) {
        this.CAPTURE_SCALE = f;
    }

    public float getCHROMA_MULTIPLIER() {
        return this.CHROMA_MULTIPLIER;
    }

    public void setCHROMA_MULTIPLIER(float f) {
        this.CHROMA_MULTIPLIER = f;
    }

    public float getCONTRAST() {
        return this.CONTRAST;
    }

    public void setCONTRAST(float f) {
        this.CONTRAST = f;
    }

    public float getCORNER_RADIUS_PX() {
        return this.CORNER_RADIUS_PX;
    }

    public void setCORNER_RADIUS_PX(float f) {
        this.CORNER_RADIUS_PX = f;
    }

    public static Tier getDeviceTier() {
        return DEVICE_TIER;
    }

    public static void setDeviceTier(Tier tier) {
        DEVICE_TIER = tier;
    }

    public float getECCENTRIC_FACTOR() {
        return this.ECCENTRIC_FACTOR;
    }

    public void setECCENTRIC_FACTOR(float f) {
        this.ECCENTRIC_FACTOR = f;
    }

    public int getHEIGHT() {
        return this.HEIGHT;
    }

    public void setHEIGHT(int i) {
        this.HEIGHT = i;
    }

    public int getMAX_LEVELS() {
        return this.MAX_LEVELS;
    }

    public void setMAX_LEVELS(int i) {
        this.MAX_LEVELS = i;
    }

    public int getMIN_SCALE_DENOM() {
        return this.MIN_SCALE_DENOM;
    }

    public void setMIN_SCALE_DENOM(int i) {
        this.MIN_SCALE_DENOM = i;
    }

    public float getMIN_SIGMA_TO_BLUR() {
        return this.MIN_SIGMA_TO_BLUR;
    }

    public void setMIN_SIGMA_TO_BLUR(float f) {
        this.MIN_SIGMA_TO_BLUR = f;
    }

    public int getPC_CAPTURE_INTERVAL_MS() {
        return this.PC_CAPTURE_INTERVAL_MS;
    }

    public void setPC_CAPTURE_INTERVAL_MS(int i) {
        this.PC_CAPTURE_INTERVAL_MS = i;
    }

    public boolean isPIXEL_COPY() {
        return this.PIXEL_COPY;
    }

    public void setPIXEL_COPY(boolean z) {
        this.PIXEL_COPY = z;
    }

    public float getREFRACTION_AMOUNT_PX() {
        return this.REFRACTION_AMOUNT_PX;
    }

    public void setREFRACTION_AMOUNT_PX(float f) {
        this.REFRACTION_AMOUNT_PX = f;
    }

    public float getREFRACTION_HEIGHT_PX() {
        return this.REFRACTION_HEIGHT_PX;
    }

    public void setREFRACTION_HEIGHT_PX(float f) {
        this.REFRACTION_HEIGHT_PX = f;
    }

    public float getSIGMA() {
        return this.SIGMA;
    }

    public void setSIGMA(float f) {
        this.SIGMA = f;
    }

    public boolean isSURFACE_VIEW() {
        return this.SURFACE_VIEW;
    }

    public void setSURFACE_VIEW(boolean z) {
        this.SURFACE_VIEW = z;
    }

    public boolean isUSE_BITMAP_565() {
        return this.USE_BITMAP_565;
    }

    public void setUSE_BITMAP_565(boolean z) {
        this.USE_BITMAP_565 = z;
    }

    public float getWHITE_POINT() {
        return this.WHITE_POINT;
    }

    public void setWHITE_POINT(float f) {
        this.WHITE_POINT = f;
    }

    public int getWIDTH() {
        return this.WIDTH;
    }

    public void setWIDTH(int i) {
        this.WIDTH = i;
    }
}
