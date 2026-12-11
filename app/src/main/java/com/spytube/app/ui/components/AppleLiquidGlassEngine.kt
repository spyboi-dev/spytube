package com.spytube.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.staticCompositionLocalOf
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Provides the sibling backdrop View (strictly excluding the floating nav overlay) so
 * [AppleLiquidGlassSurfaceView] can capture live underlying content with zero feedback loop.
 */
val LocalBackdropTargetView = staticCompositionLocalOf<View?> { null }

/**
 * Shared optical state pushed from Compose animations to the GL render thread without re-creating views.
 */
data class LiquidNavShaderParams(
    val barHeightPx: Float,
    val orbDiameterPx: Float,
    val gapPx: Float,
    val cornerRadiusPx: Float,
    val refractionHeightPx: Float,
    val refractionAmountPx: Float,
    val dispersion: Float,
    val lightAngleDeg: Float,
    val dropletCenterX: Float,
    val dropletHalfW: Float,
    val dropletHalfH: Float,
    val dropletActive: Float,
    val dropletPress: Float,
    val searchSelected: Float
)

/**
 * Real-time OpenGL ES 2.0 iOS 26 Liquid Glass navigation renderer (works seamlessly on API 24–36).
 *
 * Pipeline:
 * 1. Captures the sibling backdrop target View into a GPU-backed [SurfaceTexture] using
 *    `Surface.lockHardwareCanvas()` (zero CPU pixel readback, natively supports Coil HARDWARE bitmaps).
 * 2. Blits `samplerExternalOES` -> 2D FBO (`texClear`) and runs a Dual-Kawase pyramid (`texBlurred`).
 * 3. Evaluates dual-SDF rounded geometry (Main Capsule + Detached Circular Search Orb + transparent gap)
 *    with inward circular-meniscus refraction, RGB chromatic dispersion, gyro-reactive Fresnel rim lobes,
 *    and an interactive crystal magnifying selection droplet that bends & splits the tab glyphs cleanly.
 */
class AppleLiquidGlassSurfaceView(
    context: Context
) : TextureView(context) {

    companion object {
        private const val TAG = "AppleLiquidGlass"
        private const val CAPTURE_SCALE = 0.55f
        private const val CAPTURE_MARGIN_DP = 28f
        private const val CAPTURE_INTERVAL_MS = 28L
    }

    private val density = context.resources.displayMetrics.density
    private val marginPx = CAPTURE_MARGIN_DP * density

    @Volatile
    private var targetView: View? = null

    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var shaderParams: LiquidNavShaderParams? = null

    @Volatile
    private var pendingTabsBitmap: Bitmap? = null
    private val tabsBitmapDirty = AtomicBoolean(false)
    private val captureRequested = AtomicBoolean(true)
    private val dirtyDrawLock = Object()

    private val targetLoc = IntArray(2)
    private val hostLoc = IntArray(2)
    private var lastCaptureMs = 0L
    private var listenerAttached = false

    // Software fallback bitmap reused only if Surface.lockHardwareCanvas throws on an unusual OEM device.
    private var fallbackBitmap: Bitmap? = null
    private var fallbackCanvas: Canvas? = null
    private val useSoftwareCapture = AtomicBoolean(false)

    private var renderThread: GlassRenderThread? = null

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        if (!paused) {
            captureRequested.set(true)
            captureBackdropFrameIfDue()
        }
        true
    }

    init {
        isOpaque = false
    }

    fun setTargetView(target: View?) {
        if (targetView === target) return
        detachPreDrawListener()
        targetView = target
        attachPreDrawListener()
        captureRequested.set(true)
        invalidate()
    }

    fun updateParams(params: LiquidNavShaderParams) {
        shaderParams = params
        renderThread?.wakeRender()
    }

    fun updateOverlayBitmap(bitmap: Bitmap) {
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return
        synchronized(dirtyDrawLock) {
            pendingTabsBitmap?.recycle()
            pendingTabsBitmap = copy
            tabsBitmapDirty.set(true)
        }
        renderThread?.wakeRender()
    }

    fun setRenderingPaused(shouldPause: Boolean) {
        paused = shouldPause
        renderThread?.setPaused(shouldPause)
        if (!shouldPause) {
            captureRequested.set(true)
            captureBackdropFrameIfDue(force = true)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachPreDrawListener()
        if (renderThread == null) {
            val thread = GlassRenderThread()
            renderThread = thread
            surfaceTextureListener = thread
            thread.start()
        } else {
            surfaceTextureListener = renderThread
        }
    }

    override fun onDetachedFromWindow() {
        detachPreDrawListener()
        super.onDetachedFromWindow()
    }

    fun release() {
        detachPreDrawListener()
        surfaceTextureListener = null
        renderThread?.requestShutdown()
        renderThread = null
        synchronized(dirtyDrawLock) {
            pendingTabsBitmap?.recycle()
            pendingTabsBitmap = null
        }
        fallbackBitmap?.recycle()
        fallbackBitmap = null
        fallbackCanvas = null
    }

    private fun attachPreDrawListener() {
        val t = targetView ?: return
        if (!listenerAttached && isAttachedToWindow) {
            t.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            listenerAttached = true
        }
    }

    private fun detachPreDrawListener() {
        val t = targetView ?: return
        if (listenerAttached) {
            if (t.viewTreeObserver.isAlive) {
                t.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            }
            listenerAttached = false
        }
    }

    internal fun captureBackdropFrameIfDue(force: Boolean = false) {
        if (paused) return
        val thread = renderThread ?: return
        val target = targetView ?: return
        if (!isAttachedToWindow || !target.isAttachedToWindow) return
        val vw = width
        val vh = height
        if (vw <= 0 || vh <= 0 || target.width <= 0 || target.height <= 0) return

        val now = SystemClock.uptimeMillis()
        if (!force && !captureRequested.get()) return
        if (!force && now - lastCaptureMs < CAPTURE_INTERVAL_MS) return

        val extW = vw + 2f * marginPx
        val extH = vh + 2f * marginPx
        val capW = max(8, (extW * CAPTURE_SCALE).roundToInt())
        val capH = max(8, (extH * CAPTURE_SCALE).roundToInt())

        target.getLocationInWindow(targetLoc)
        getLocationInWindow(hostLoc)
        val relX = (hostLoc[0] - targetLoc[0]).toFloat()
        val relY = (hostLoc[1] - targetLoc[1]).toFloat()

        if (!useSoftwareCapture.get() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val captureSurface = thread.getValidCaptureSurface(capW, capH)
            if (captureSurface != null) {
                try {
                    val hwCanvas = captureSurface.lockHardwareCanvas()
                    try {
                        drawTargetToCanvas(hwCanvas, target, capW, capH, extW, extH, relX, relY)
                    } finally {
                        captureSurface.unlockCanvasAndPost(hwCanvas)
                    }
                    lastCaptureMs = now
                    captureRequested.set(false)
                    return
                } catch (t: Throwable) {
                    Log.w(TAG, "Hardware capture fallback activated", t)
                    useSoftwareCapture.set(true)
                }
            }
        }

        // Software fallback path if hardware Surface capture cannot initialize on a device
        try {
            var bmp = fallbackBitmap
            if (bmp == null || bmp.width != capW || bmp.height != capH) {
                bmp?.recycle()
                bmp = Bitmap.createBitmap(capW, capH, Bitmap.Config.ARGB_8888)
                fallbackBitmap = bmp
                fallbackCanvas = Canvas(bmp)
            }
            val canvas = fallbackCanvas ?: Canvas(bmp).also { fallbackCanvas = it }
            drawTargetToCanvas(canvas, target, capW, capH, extW, extH, relX, relY)
            thread.submitFallbackBitmap(bmp)
            lastCaptureMs = now
            captureRequested.set(false)
        } catch (_: Throwable) {
            // Silently ignore transient layout states
        }
    }

    private fun drawTargetToCanvas(
        canvas: Canvas,
        target: View,
        capW: Int,
        capH: Int,
        extW: Float,
        extH: Float,
        relX: Float,
        relY: Float
    ) {
        canvas.drawColor(Color.rgb(10, 12, 18), PorterDuff.Mode.SRC)
        val save = canvas.save()
        canvas.scale(capW / extW, capH / extH)
        canvas.translate(marginPx - relX, marginPx - relY)
        target.draw(canvas)
        canvas.restoreToCount(save)
    }

    // ── OpenGL ES 2.0 Render Thread ────────────────────────────────────────────────────────

    private inner class GlassRenderThread : Thread("LiquidGlassGL"), TextureView.SurfaceTextureListener {

        private val msgDraw = 1
        private val msgResize = 2
        private val msgWakeCapture = 3

        private val surfaceLock = Object()
        private var windowSurfaceTex: SurfaceTexture? = null
        private var viewW = 0
        private var viewH = 0
        private var capW = 0
        private var capH = 0

        @Volatile
        private var glPaused = false

        @Volatile
        private var exitRequested = false

        private var glHandler: Handler? = null
        private var choreographer: Choreographer? = null
        private val uiHandler = Handler(Looper.getMainLooper())

        private var egl: EGL10? = null
        private var eglDisplay: EGLDisplay = EGL10.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL10.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL10.EGL_NO_SURFACE

        // GPU resources
        private var vboQuad = 0
        private var progOesBlit = 0
        private var progKawaseDown = 0
        private var progKawaseUp = 0
        private var progLiquid = 0

        private var oesTexId = 0
        private var captureSurfTex: SurfaceTexture? = null
        private var captureSurface: Surface? = null
        private var captureSurfaceW = 0
        private var captureSurfaceH = 0
        private val stMatrix = FloatArray(16)
        private val oesFrameAvailable = AtomicBoolean(false)
        private var hasFirstBackdrop = false

        private var tabsTexId = 0
        private var hasTabsTex = false

        // Offscreen 2D textures: [0] = clear capture, [1] = blurred output
        private val fboBase = IntArray(2)
        private val texBase = IntArray(2)
        private val pyrTex = ArrayList<Int>()
        private val pyrFbo = ArrayList<Int>()
        private val pyrW = ArrayList<Int>()
        private val pyrH = ArrayList<Int>()

        // Fallback bitmap handoff
        private val fallbackLock = Object()
        private var pendingFallbackBmp: Bitmap? = null
        private var fallbackTexDirty = false

        // Shader uniform & attrib caches
        private var oesAttrPos = 0
        private var oesAttrTex = 0
        private var oesUniTex = 0
        private var oesUniMatrix = 0

        private var kawDownAttrPos = 0
        private var kawDownAttrTex = 0
        private var kawDownUniTex = 0
        private var kawDownUniInv = 0

        private var kawUpAttrPos = 0
        private var kawUpAttrTex = 0
        private var kawUpUniTex = 0
        private var kawUpUniInv = 0

        private var liqAttrPos = 0
        private var liqAttrTex = 0
        private var liqUniClear = 0
        private var liqUniBlur = 0
        private var liqUniTabs = 0
        private var liqUniHasTabs = 0
        private var liqUniViewSize = 0
        private var liqUniExtSize = 0
        private var liqUniMargin = 0
        private var liqUniDensity = 0
        private var liqUniCapCenter = 0
        private var liqUniCapHalf = 0
        private var liqUniCapRad = 0
        private var liqUniOrbCenter = 0
        private var liqUniOrbHalf = 0
        private var liqUniOrbRad = 0
        private var liqUniDropCenter = 0
        private var liqUniDropHalf = 0
        private var liqUniDropRad = 0
        private var liqUniDropActive = 0
        private var liqUniDropPress = 0
        private var liqUniSearchSel = 0
        private var liqUniRefractH = 0
        private var liqUniRefractAmt = 0
        private var liqUniDispersion = 0
        private var liqUniLightDir = 0

        private val frameCallback = Choreographer.FrameCallback {
            if (!exitRequested && !glPaused) {
                glHandler?.obtainMessage(msgDraw)?.sendToTarget()
            }
        }

        fun getValidCaptureSurface(reqW: Int, reqH: Int): Surface? {
            synchronized(surfaceLock) {
                val surf = captureSurface
                if (surf != null && surf.isValid && captureSurfaceW == reqW && captureSurfaceH == reqH) {
                    return surf
                }
                return null
            }
        }

        fun submitFallbackBitmap(bmp: Bitmap) {
            synchronized(fallbackLock) {
                if (pendingFallbackBmp == null || pendingFallbackBmp?.width != bmp.width || pendingFallbackBmp?.height != bmp.height) {
                    pendingFallbackBmp?.recycle()
                    pendingFallbackBmp = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                }
                val dst = pendingFallbackBmp!!
                val c = Canvas(dst)
                c.drawBitmap(bmp, 0f, 0f, null)
                fallbackTexDirty = true
            }
            wakeRender()
        }

        fun setPaused(pause: Boolean) {
            glPaused = pause
            if (!pause) {
                glHandler?.post {
                    choreographer?.postFrameCallback(frameCallback)
                    glHandler?.obtainMessage(msgDraw)?.sendToTarget()
                }
            }
        }

        fun wakeRender() {
            val h = glHandler ?: return
            if (!glPaused && !exitRequested) {
                h.removeMessages(msgDraw)
                h.obtainMessage(msgDraw).sendToTarget()
            }
        }

        fun requestShutdown() {
            exitRequested = true
            val h = glHandler
            if (h != null) {
                h.post {
                    choreographer?.removeFrameCallback(frameCallback)
                    Looper.myLooper()?.quitSafely()
                }
            }
            interrupt()
        }

        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            synchronized(surfaceLock) {
                windowSurfaceTex = surface
                viewW = width
                viewH = height
                surfaceLock.notifyAll()
            }
            glHandler?.obtainMessage(msgResize, width, height)?.sendToTarget()
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            synchronized(surfaceLock) {
                viewW = width
                viewH = height
            }
            glHandler?.obtainMessage(msgResize, width, height)?.sendToTarget()
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            requestShutdown()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

        override fun run() {
            Looper.prepare()
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            choreographer = Choreographer.getInstance()
            glHandler = Handler(Looper.myLooper()!!) { msg ->
                handleMessage(msg)
                true
            }
            waitForWindowSurface()
            if (exitRequested || !initEglAndGl()) {
                cleanupGl()
                return
            }
            reallocateSizeResources()
            choreographer?.postFrameCallback(frameCallback)
            uiHandler.post { captureBackdropFrameIfDue(force = true) }
            Looper.loop()
            cleanupGl()
        }

        private fun waitForWindowSurface() {
            synchronized(surfaceLock) {
                while (windowSurfaceTex == null && !exitRequested && !isInterrupted) {
                    try {
                        surfaceLock.wait()
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }

        private fun handleMessage(msg: Message) {
            if (exitRequested) return
            when (msg.what) {
                msgResize -> {
                    reallocateSizeResources()
                    uiHandler.post { captureBackdropFrameIfDue(force = true) }
                    renderFrame()
                }
                msgDraw -> {
                    renderFrame()
                    if (!glPaused && !exitRequested) {
                        choreographer?.removeFrameCallback(frameCallback)
                        choreographer?.postFrameCallback(frameCallback)
                    }
                }
            }
        }

        private fun initEglAndGl(): Boolean {
            return try {
                val eglInstance = EGLContext.getEGL() as EGL10
                egl = eglInstance
                eglDisplay = eglInstance.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
                eglInstance.eglInitialize(eglDisplay, IntArray(2))
                val configSpec = intArrayOf(
                    EGL10.EGL_RENDERABLE_TYPE, 4,
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val numCfg = IntArray(1)
                eglInstance.eglChooseConfig(eglDisplay, configSpec, configs, 1, numCfg)
                val cfg = configs[0] ?: return false
                eglContext = eglInstance.eglCreateContext(
                    eglDisplay,
                    cfg,
                    EGL10.EGL_NO_CONTEXT,
                    intArrayOf(0x3098, 2, EGL10.EGL_NONE)
                )
                eglSurface = eglInstance.eglCreateWindowSurface(eglDisplay, cfg, windowSurfaceTex, null)
                if (!eglInstance.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                    return false
                }
                initProgramsAndBuffers()
                true
            } catch (t: Throwable) {
                Log.e(TAG, "EGL init failed", t)
                false
            }
        }

        private fun initProgramsAndBuffers() {
            vboQuad = createQuadVbo()
            progOesBlit = linkProgram(LiquidGlassShaders.OES_VERT, LiquidGlassShaders.OES_FRAG)
            progKawaseDown = linkProgram(LiquidGlassShaders.QUAD_VERT, LiquidGlassShaders.KAWASE_DOWN_FRAG)
            progKawaseUp = linkProgram(LiquidGlassShaders.QUAD_VERT, LiquidGlassShaders.KAWASE_UP_FRAG)
            progLiquid = linkProgram(LiquidGlassShaders.FLIPPED_VERT, LiquidGlassShaders.APPLE_LIQUID_FRAG)

            oesAttrPos = GLES20.glGetAttribLocation(progOesBlit, "a_Position")
            oesAttrTex = GLES20.glGetAttribLocation(progOesBlit, "a_TexCoord")
            oesUniTex = GLES20.glGetUniformLocation(progOesBlit, "u_OesTex")
            oesUniMatrix = GLES20.glGetUniformLocation(progOesBlit, "uTexMatrix")

            kawDownAttrPos = GLES20.glGetAttribLocation(progKawaseDown, "a_Position")
            kawDownAttrTex = GLES20.glGetAttribLocation(progKawaseDown, "a_TexCoord")
            kawDownUniTex = GLES20.glGetUniformLocation(progKawaseDown, "u_Texture")
            kawDownUniInv = GLES20.glGetUniformLocation(progKawaseDown, "uInvSrcRes")

            kawUpAttrPos = GLES20.glGetAttribLocation(progKawaseUp, "a_Position")
            kawUpAttrTex = GLES20.glGetAttribLocation(progKawaseUp, "a_TexCoord")
            kawUpUniTex = GLES20.glGetUniformLocation(progKawaseUp, "u_Texture")
            kawUpUniInv = GLES20.glGetUniformLocation(progKawaseUp, "uInvSrcRes")

            liqAttrPos = GLES20.glGetAttribLocation(progLiquid, "a_Position")
            liqAttrTex = GLES20.glGetAttribLocation(progLiquid, "a_TexCoord")
            liqUniClear = GLES20.glGetUniformLocation(progLiquid, "u_TexClear")
            liqUniBlur = GLES20.glGetUniformLocation(progLiquid, "u_TexBlur")
            liqUniTabs = GLES20.glGetUniformLocation(progLiquid, "u_TabsTex")
            liqUniHasTabs = GLES20.glGetUniformLocation(progLiquid, "uHasTabs")
            liqUniViewSize = GLES20.glGetUniformLocation(progLiquid, "uViewSize")
            liqUniExtSize = GLES20.glGetUniformLocation(progLiquid, "uExtSize")
            liqUniMargin = GLES20.glGetUniformLocation(progLiquid, "uMarginPx")
            liqUniDensity = GLES20.glGetUniformLocation(progLiquid, "uDensity")
            liqUniCapCenter = GLES20.glGetUniformLocation(progLiquid, "uCapCenter")
            liqUniCapHalf = GLES20.glGetUniformLocation(progLiquid, "uCapHalf")
            liqUniCapRad = GLES20.glGetUniformLocation(progLiquid, "uCapRadius")
            liqUniOrbCenter = GLES20.glGetUniformLocation(progLiquid, "uOrbCenter")
            liqUniOrbHalf = GLES20.glGetUniformLocation(progLiquid, "uOrbHalf")
            liqUniOrbRad = GLES20.glGetUniformLocation(progLiquid, "uOrbRadius")
            liqUniDropCenter = GLES20.glGetUniformLocation(progLiquid, "uDropCenter")
            liqUniDropHalf = GLES20.glGetUniformLocation(progLiquid, "uDropHalf")
            liqUniDropRad = GLES20.glGetUniformLocation(progLiquid, "uDropRadius")
            liqUniDropActive = GLES20.glGetUniformLocation(progLiquid, "uDropActive")
            liqUniDropPress = GLES20.glGetUniformLocation(progLiquid, "uDropPress")
            liqUniSearchSel = GLES20.glGetUniformLocation(progLiquid, "uSearchSelected")
            liqUniRefractH = GLES20.glGetUniformLocation(progLiquid, "uRefractionHeight")
            liqUniRefractAmt = GLES20.glGetUniformLocation(progLiquid, "uRefractionAmount")
            liqUniDispersion = GLES20.glGetUniformLocation(progLiquid, "uDispersion")
            liqUniLightDir = GLES20.glGetUniformLocation(progLiquid, "uLightDir")

            val tex = IntArray(2)
            GLES20.glGenTextures(2, tex, 0)
            oesTexId = tex[0]
            tabsTexId = tex[1]

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tabsTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        private fun reallocateSizeResources() {
            val vw: Int
            val vh: Int
            synchronized(surfaceLock) {
                vw = viewW
                vh = viewH
            }
            if (vw <= 0 || vh <= 0) return

            windowSurfaceTex?.setDefaultBufferSize(vw, vh)
            val extW = vw + 2f * marginPx
            val extH = vh + 2f * marginPx
            capW = max(8, (extW * CAPTURE_SCALE).roundToInt())
            capH = max(8, (extH * CAPTURE_SCALE).roundToInt())

            synchronized(surfaceLock) {
                if (captureSurfTex == null) {
                    captureSurfTex = SurfaceTexture(oesTexId).apply {
                        setDefaultBufferSize(capW, capH)
                        setOnFrameAvailableListener({
                            oesFrameAvailable.set(true)
                            wakeRender()
                        }, glHandler)
                    }
                    captureSurface = Surface(captureSurfTex)
                } else {
                    captureSurfTex?.setDefaultBufferSize(capW, capH)
                }
                captureSurfaceW = capW
                captureSurfaceH = capH
            }

            deleteFboPyramid()
            GLES20.glGenTextures(2, texBase, 0)
            GLES20.glGenFramebuffers(2, fboBase, 0)
            for (i in 0..1) {
                allocRgbaTex(texBase[i], capW, capH)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboBase[i])
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D,
                    texBase[i],
                    0
                )
            }

            // 4-step Dual-Kawase pyramid gives velvety Apple optical frost without ringing or text punch-through
            var lw = capW
            var lh = capH
            for (level in 0 until 4) {
                lw = max(2, lw / 2)
                lh = max(2, lh / 2)
                val t = IntArray(1)
                val f = IntArray(1)
                GLES20.glGenTextures(1, t, 0)
                GLES20.glGenFramebuffers(1, f, 0)
                allocRgbaTex(t[0], lw, lh)
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D,
                    t[0],
                    0
                )
                pyrTex.add(t[0])
                pyrFbo.add(f[0])
                pyrW.add(lw)
                pyrH.add(lh)
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }

        private fun renderFrame() {
            if (viewW <= 0 || viewH <= 0 || texBase[0] == 0) return

            uploadPendingTabsBitmap()

            var updatedBackdrop = false
            if (oesFrameAvailable.compareAndSet(true, false)) {
                try {
                    val surfTex = captureSurfTex
                    if (surfTex != null) {
                        surfTex.updateTexImage()
                        surfTex.getTransformMatrix(stMatrix)
                        blitOesToClearFbo()
                        updatedBackdrop = true
                        hasFirstBackdrop = true
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "updateTexImage failed", t)
                }
            }

            if (fallbackTexDirty) {
                synchronized(fallbackLock) {
                    val bmp = pendingFallbackBmp
                    if (bmp != null && !bmp.isRecycled) {
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBase[0])
                        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
                        fallbackTexDirty = false
                        updatedBackdrop = true
                        hasFirstBackdrop = true
                    }
                }
            }

            if (!hasFirstBackdrop) {
                uiHandler.post { captureBackdropFrameIfDue(force = true) }
                return
            }

            if (updatedBackdrop) {
                runDualKawaseBlur()
            }

            val params = shaderParams ?: return
            drawCompositeLiquidGlass(params)
            egl?.eglSwapBuffers(eglDisplay, eglSurface)
        }

        private fun uploadPendingTabsBitmap() {
            if (!tabsBitmapDirty.compareAndSet(true, false)) return
            val bmp: Bitmap?
            synchronized(dirtyDrawLock) {
                bmp = pendingTabsBitmap
                pendingTabsBitmap = null
            }
            if (bmp != null && !bmp.isRecycled) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tabsTexId)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                hasTabsTex = true
                bmp.recycle()
            }
        }

        private fun blitOesToClearFbo() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboBase[0])
            GLES20.glViewport(0, 0, capW, capH)
            GLES20.glUseProgram(progOesBlit)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboQuad)
            GLES20.glEnableVertexAttribArray(oesAttrPos)
            GLES20.glEnableVertexAttribArray(oesAttrTex)
            GLES20.glVertexAttribPointer(oesAttrPos, 2, GLES20.GL_FLOAT, false, 16, 0)
            GLES20.glVertexAttribPointer(oesAttrTex, 2, GLES20.GL_FLOAT, false, 16, 8)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glUniform1i(oesUniTex, 0)
            GLES20.glUniformMatrix4fv(oesUniMatrix, 1, false, stMatrix, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(oesAttrPos)
            GLES20.glDisableVertexAttribArray(oesAttrTex)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        private fun runDualKawaseBlur() {
            if (pyrTex.isEmpty()) return
            GLES20.glUseProgram(progKawaseDown)
            var srcTex = texBase[0]
            var srcW = capW
            var srcH = capH
            for (i in pyrTex.indices) {
                val dw = pyrW[i]
                val dh = pyrH[i]
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pyrFbo[i])
                GLES20.glViewport(0, 0, dw, dh)
                GLES20.glUniform2f(kawDownUniInv, 1.0f / srcW, 1.0f / srcH)
                drawKawaseQuad(srcTex, kawDownAttrPos, kawDownAttrTex, kawDownUniTex)
                srcTex = pyrTex[i]
                srcW = dw
                srcH = dh
            }
            GLES20.glUseProgram(progKawaseUp)
            for (i in pyrTex.size - 2 downTo -1) {
                val dstFbo = if (i < 0) fboBase[1] else pyrFbo[i]
                val dstW = if (i < 0) capW else pyrW[i]
                val dstH = if (i < 0) capH else pyrH[i]
                val dstTex = if (i < 0) texBase[1] else pyrTex[i]
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, dstFbo)
                GLES20.glViewport(0, 0, dstW, dstH)
                GLES20.glUniform2f(kawUpUniInv, 1.0f / srcW, 1.0f / srcH)
                drawKawaseQuad(srcTex, kawUpAttrPos, kawUpAttrTex, kawUpUniTex)
                srcTex = dstTex
                srcW = dstW
                srcH = dstH
            }
        }

        private fun drawKawaseQuad(texId: Int, attrPos: Int, attrTex: Int, uniTex: Int) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboQuad)
            GLES20.glEnableVertexAttribArray(attrPos)
            GLES20.glEnableVertexAttribArray(attrTex)
            GLES20.glVertexAttribPointer(attrPos, 2, GLES20.GL_FLOAT, false, 16, 0)
            GLES20.glVertexAttribPointer(attrTex, 2, GLES20.GL_FLOAT, false, 16, 8)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(uniTex, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(attrPos)
            GLES20.glDisableVertexAttribArray(attrTex)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        private fun drawCompositeLiquidGlass(p: LiquidNavShaderParams) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewW, viewH)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(progLiquid)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboQuad)
            GLES20.glEnableVertexAttribArray(liqAttrPos)
            GLES20.glEnableVertexAttribArray(liqAttrTex)
            GLES20.glVertexAttribPointer(liqAttrPos, 2, GLES20.GL_FLOAT, false, 16, 0)
            GLES20.glVertexAttribPointer(liqAttrTex, 2, GLES20.GL_FLOAT, false, 16, 8)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBase[0])
            GLES20.glUniform1i(liqUniClear, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texBase[1])
            GLES20.glUniform1i(liqUniBlur, 1)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tabsTexId)
            GLES20.glUniform1i(liqUniTabs, 2)
            GLES20.glUniform1f(liqUniHasTabs, if (hasTabsTex) 1.0f else 0.0f)

            val vw = viewW.toFloat()
            val vh = viewH.toFloat()
            val extW = vw + 2f * marginPx
            val extH = vh + 2f * marginPx
            val centerY = vh * 0.5f

            val orbD = p.orbDiameterPx.coerceAtMost(vw * 0.35f)
            val gap = p.gapPx
            val capW = (vw - orbD - gap).coerceAtLeast(p.barHeightPx)
            val capHalfW = capW * 0.5f
            val capHalfH = p.barHeightPx * 0.5f
            val capRad = min(p.cornerRadiusPx, min(capHalfW, capHalfH))

            val orbHalf = orbD * 0.5f
            val orbCenterX = vw - orbHalf

            GLES20.glUniform2f(liqUniViewSize, vw, vh)
            GLES20.glUniform2f(liqUniExtSize, extW, extH)
            GLES20.glUniform1f(liqUniMargin, marginPx)
            GLES20.glUniform1f(liqUniDensity, density)

            GLES20.glUniform2f(liqUniCapCenter, capHalfW, centerY)
            GLES20.glUniform2f(liqUniCapHalf, capHalfW, capHalfH)
            GLES20.glUniform1f(liqUniCapRad, capRad)

            GLES20.glUniform2f(liqUniOrbCenter, orbCenterX, centerY)
            GLES20.glUniform2f(liqUniOrbHalf, orbHalf, orbHalf)
            GLES20.glUniform1f(liqUniOrbRad, orbHalf)

            val clampedDropX = p.dropletCenterX.coerceIn(p.dropletHalfW + 3f * density, capW - p.dropletHalfW - 3f * density)
            val dropRad = min(p.dropletHalfH, p.dropletHalfW)
            GLES20.glUniform2f(liqUniDropCenter, clampedDropX, centerY)
            GLES20.glUniform2f(liqUniDropHalf, p.dropletHalfW, p.dropletHalfH)
            GLES20.glUniform1f(liqUniDropRad, dropRad)
            GLES20.glUniform1f(liqUniDropActive, p.dropletActive)
            GLES20.glUniform1f(liqUniDropPress, p.dropletPress)
            GLES20.glUniform1f(liqUniSearchSel, p.searchSelected)

            GLES20.glUniform1f(liqUniRefractH, p.refractionHeightPx)
            GLES20.glUniform1f(liqUniRefractAmt, -kotlin.math.abs(p.refractionAmountPx))
            GLES20.glUniform1f(liqUniDispersion, p.dispersion)

            val rad = Math.toRadians(p.lightAngleDeg.toDouble())
            GLES20.glUniform2f(liqUniLightDir, cos(rad).toFloat(), sin(rad).toFloat())

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(liqAttrPos)
            GLES20.glDisableVertexAttribArray(liqAttrTex)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        private fun deleteFboPyramid() {
            if (texBase[0] != 0) GLES20.glDeleteTextures(2, texBase, 0)
            if (fboBase[0] != 0) GLES20.glDeleteFramebuffers(2, fboBase, 0)
            texBase[0] = 0; texBase[1] = 0
            fboBase[0] = 0; fboBase[1] = 0

            if (pyrTex.isNotEmpty()) {
                val arr = pyrTex.toIntArray()
                GLES20.glDeleteTextures(arr.size, arr, 0)
            }
            if (pyrFbo.isNotEmpty()) {
                val arr = pyrFbo.toIntArray()
                GLES20.glDeleteFramebuffers(arr.size, arr, 0)
            }
            pyrTex.clear()
            pyrFbo.clear()
            pyrW.clear()
            pyrH.clear()
        }

        private fun cleanupGl() {
            synchronized(surfaceLock) {
                captureSurface?.release()
                captureSurface = null
                captureSurfTex?.release()
                captureSurfTex = null
            }
            deleteFboPyramid()
            if (oesTexId != 0) GLES20.glDeleteTextures(1, intArrayOf(oesTexId), 0)
            if (tabsTexId != 0) GLES20.glDeleteTextures(1, intArrayOf(tabsTexId), 0)
            if (vboQuad != 0) GLES20.glDeleteBuffers(1, intArrayOf(vboQuad), 0)
            egl?.let { e ->
                if (eglDisplay != EGL10.EGL_NO_DISPLAY) {
                    e.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                    if (eglSurface != EGL10.EGL_NO_SURFACE) e.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL10.EGL_NO_CONTEXT) e.eglDestroyContext(eglDisplay, eglContext)
                    e.eglTerminate(eglDisplay)
                }
            }
        }
    }

    private fun allocRgbaTex(texId: Int, w: Int, h: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun createQuadVbo(): Int {
        val data = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data).position(0)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    private fun linkProgram(vertSrc: String, fragSrc: String): Int {
        val v = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, v)
        GLES20.glAttachShader(prog, f)
        GLES20.glLinkProgram(prog)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            throw RuntimeException("Program link error: ${GLES20.glGetProgramInfoLog(prog)}")
        }
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, src)
        GLES20.glCompileShader(id)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            throw RuntimeException("Shader compile error: ${GLES20.glGetShaderInfoLog(id)}")
        }
        return id
    }
}

private object LiquidGlassShaders {

    const val OES_VERT = """
        attribute vec4 a_Position;
        attribute vec2 a_TexCoord;
        uniform mat4 uTexMatrix;
        varying vec2 v_T;
        void main() {
            gl_Position = a_Position;
            v_T = (uTexMatrix * vec4(a_TexCoord, 0.0, 1.0)).xy;
        }
    """

    const val OES_FRAG = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        uniform samplerExternalOES u_OesTex;
        varying vec2 v_T;
        void main() {
            gl_FragColor = texture2D(u_OesTex, v_T);
        }
    """

    const val QUAD_VERT = """
        attribute vec4 a_Position;
        attribute vec2 a_TexCoord;
        varying vec2 v_T;
        void main() {
            gl_Position = a_Position;
            v_T = a_TexCoord;
        }
    """

    const val FLIPPED_VERT = """
        attribute vec4 a_Position;
        attribute vec2 a_TexCoord;
        varying vec2 v_T;
        void main() {
            gl_Position = a_Position;
            v_T = vec2(a_TexCoord.x, 1.0 - a_TexCoord.y);
        }
    """

    const val KAWASE_DOWN_FRAG = """
        precision mediump float;
        uniform sampler2D u_Texture;
        uniform vec2 uInvSrcRes;
        varying vec2 v_T;
        vec4 S(vec2 o) {
            return texture2D(u_Texture, clamp(v_T + o * uInvSrcRes, vec2(0.002), vec2(0.998)));
        }
        void main() {
            vec4 c = S(vec2(0.0, 0.0)) * 4.0;
            c += S(vec2(-1.6, -1.6));
            c += S(vec2( 1.6, -1.6));
            c += S(vec2(-1.6,  1.6));
            c += S(vec2( 1.6,  1.6));
            gl_FragColor = c * 0.125;
        }
    """

    const val KAWASE_UP_FRAG = """
        precision mediump float;
        uniform sampler2D u_Texture;
        uniform vec2 uInvSrcRes;
        varying vec2 v_T;
        vec4 S(vec2 o) {
            return texture2D(u_Texture, clamp(v_T + o * uInvSrcRes, vec2(0.002), vec2(0.998)));
        }
        void main() {
            vec2 d = vec2(1.45);
            vec4 sum = S(vec2(-d.x * 2.0, 0.0)) + S(vec2(d.x * 2.0, 0.0))
                     + S(vec2(0.0, -d.y * 2.0)) + S(vec2(0.0, d.y * 2.0));
            sum += 2.0 * (
                S(vec2(-d.x, -d.y)) + S(vec2( d.x, -d.y)) +
                S(vec2(-d.x,  d.y)) + S(vec2( d.x,  d.y))
            );
            gl_FragColor = sum / 12.0;
        }
    """

    /**
     * Authentic iOS 26 Dual-SDF + Sliding Magnifying Droplet shader.
     * Supports Left Capsule + 10dp Gap + Right Detached Search Orb with inward meniscus refraction,
     * prismatic RGB chromatic dispersion, adaptive clarity, and gyro-reactive specular rim lighting.
     */
    const val APPLE_LIQUID_FRAG = """
        precision highp float;

        uniform sampler2D u_TexClear;
        uniform sampler2D u_TexBlur;
        uniform sampler2D u_TabsTex;
        uniform float uHasTabs;

        uniform vec2 uViewSize;
        uniform vec2 uExtSize;
        uniform float uMarginPx;
        uniform float uDensity;

        uniform vec2 uCapCenter;
        uniform vec2 uCapHalf;
        uniform float uCapRadius;

        uniform vec2 uOrbCenter;
        uniform vec2 uOrbHalf;
        uniform float uOrbRadius;

        uniform vec2 uDropCenter;
        uniform vec2 uDropHalf;
        uniform float uDropRadius;
        uniform float uDropActive;
        uniform float uDropPress;
        uniform float uSearchSelected;

        uniform float uRefractionHeight;
        uniform float uRefractionAmount;
        uniform float uDispersion;
        uniform vec2 uLightDir;

        varying vec2 v_T;

        float sdRound(vec2 p, vec2 h, float r) {
            vec2 inner = max(h - vec2(r), vec2(0.0));
            vec2 d = abs(p) - inner;
            return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - r;
        }

        vec2 gradSdRound(vec2 p, vec2 h, float r) {
            vec2 inner = max(h - vec2(r), vec2(0.0));
            vec2 q = abs(p) - inner;
            vec2 sp = vec2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
            if (q.x >= 0.0 && q.y >= 0.0) {
                float len = length(q);
                return len > 0.001 ? sp * (q / len) : sp * vec2(0.7071);
            }
            return (-q.x < -q.y) ? vec2(sp.x, 0.0) : vec2(0.0, sp.y);
        }

        vec2 safeNorm(vec2 v) {
            float l = length(v);
            return l > 0.0005 ? v / l : vec2(0.0, -1.0);
        }

        float circleMeniscus(float x) {
            float c = clamp(x, 0.0, 1.0);
            return 1.0 - sqrt(max(0.0, 1.0 - c * c));
        }

        vec2 pxToExtUv(vec2 pxV) {
            vec2 u = (pxV + vec2(uMarginPx)) / uExtSize;
            return vec2(clamp(u.x, 0.002, 0.998), clamp(1.0 - u.y, 0.002, 0.998));
        }

        vec2 pxToTabUv(vec2 pxV) {
            vec2 u = pxV / uViewSize;
            return vec2(clamp(u.x, 0.001, 0.999), clamp(u.y, 0.001, 0.999));
        }

        vec3 sampleDualDisp(vec2 pxV, vec2 dispPx, float clearMix) {
            vec2 uvG = pxToExtUv(pxV);
            vec2 uvR = pxToExtUv(pxV + dispPx);
            vec2 uvB = pxToExtUv(pxV - dispPx);

            vec3 blurRgb = vec3(
                texture2D(u_TexBlur, uvR).r,
                texture2D(u_TexBlur, uvG).g,
                texture2D(u_TexBlur, uvB).b
            );
            vec3 clearRgb = vec3(
                texture2D(u_TexClear, uvR).r,
                texture2D(u_TexClear, uvG).g,
                texture2D(u_TexClear, uvB).b
            );
            return mix(blurRgb, clearRgb, clamp(clearMix, 0.0, 1.0));
        }

        vec4 sampleTabDisp(vec2 pxV, vec2 dispPx) {
            vec2 uvG = pxToTabUv(pxV);
            vec2 uvR = pxToTabUv(pxV + dispPx);
            vec2 uvB = pxToTabUv(pxV - dispPx);
            vec4 g = texture2D(u_TabsTex, uvG);
            float r = texture2D(u_TabsTex, uvR).r;
            float b = texture2D(u_TabsTex, uvB).b;
            float a = max(g.a, max(texture2D(u_TabsTex, uvR).a, texture2D(u_TabsTex, uvB).a) * 0.72);
            return vec4(r, g.g, b, a);
        }

        void main() {
            vec2 pxV = v_T * uViewSize;

            float sdCap = sdRound(pxV - uCapCenter, uCapHalf, uCapRadius);
            float sdOrb = sdRound(pxV - uOrbCenter, uOrbHalf, uOrbRadius);
            bool inOrb = sdOrb < sdCap;
            float sd = min(sdCap, sdOrb);

            // Clean sub-pixel AA mask across capsule and circular orb (transparent 10dp gap between them)
            float aa = 1.0 - smoothstep(-1.1, 0.7, sd);
            if (aa <= 0.002) {
                gl_FragColor = vec4(0.0);
                return;
            }

            vec2 shapeCenter = inOrb ? uOrbCenter : uCapCenter;
            vec2 shapeHalf = inOrb ? uOrbHalf : uCapHalf;
            float shapeRad = inOrb ? uOrbRadius : uCapRadius;
            vec2 cp = pxV - shapeCenter;
            vec2 n = safeNorm(gradSdRound(cp, shapeHalf, shapeRad));
            vec2 radial = safeNorm(cp);

            // ── 1. Outer Capsule & Search Orb Meniscus Refraction ──
            float rh = uRefractionHeight;
            float ra = inOrb ? (uRefractionAmount * 0.88) : uRefractionAmount;
            vec2 refrBgPx = shapeCenter + cp / (inOrb ? 1.045 : 1.022);
            float rimCurve = 0.0;
            if (-sd <= rh) {
                float t = clamp(1.0 - (-sd / max(rh, 1.0)), 0.0, 1.0);
                rimCurve = circleMeniscus(pow(t, 1.25));
                vec2 dir = safeNorm(n + 0.28 * radial);
                refrBgPx = pxV + (rimCurve * ra) * dir;
            }

            // ── 2. Interactive Morphing Sliding Droplet Lens (inside Left Capsule) ──
            float sdDrop = (!inOrb && uDropActive > 0.01)
                ? sdRound(pxV - uDropCenter, uDropHalf, uDropRadius)
                : 10000.0;
            float dropMask = (1.0 - smoothstep(-1.1, 0.7, sdDrop)) * uDropActive;
            float dropCurve = 0.0;
            vec2 dropRefrBgPx = refrBgPx;
            vec2 dropRefrTabPx = pxV;

            if (dropMask > 0.002) {
                vec2 dCp = pxV - uDropCenter;
                vec2 dN = safeNorm(gradSdRound(dCp, uDropHalf, uDropRadius));
                vec2 dRadial = safeNorm(dCp);
                float dRh = mix(7.0, 12.0, uDropPress) * uDensity;
                float dRa = -mix(8.0, 18.0, uDropPress) * uDensity;

                // Subtle convex water-bead magnification inside center
                dropRefrTabPx = uDropCenter + dCp / mix(1.03, 1.13, uDropPress);
                dropRefrBgPx  = uDropCenter + (refrBgPx - uDropCenter) / mix(1.02, 1.10, uDropPress);

                if (-sdDrop <= dRh) {
                    float dt = clamp(1.0 - (-sdDrop / max(dRh, 1.0)), 0.0, 1.0);
                    dropCurve = circleMeniscus(pow(dt, 1.2));
                    vec2 dDir = safeNorm(dN + 0.35 * dRadial);
                    dropRefrTabPx = pxV + (dropCurve * dRa * 0.65) * dDir;
                    dropRefrBgPx  = refrBgPx + (dropCurve * dRa) * dDir;
                }
            }

            vec2 finalBgPx = mix(refrBgPx, dropRefrBgPx, dropMask);

            // Chromatic RGB dispersion concentrated on curved glass bevels & active dragged droplet
            vec2 bgDisp = (rimCurve * 0.70 * n + dropCurve * mix(0.22, 0.90, uDropPress) * dropMask * radial)
                * uDispersion * uDensity * (0.45 + 0.75 * abs(n.x * n.y));

            // Center sits in silky frosted bokeh (clearMix = 0.0); outer meniscus & pressed droplet turn crystal-clear
            float clearMix = 0.42 * pow(rimCurve, 1.35)
                + dropMask * pow(clamp(uDropPress, 0.0, 1.0), 0.65) * 0.78;

            vec3 glassRgb = sampleDualDisp(finalBgPx, bgDisp, clearMix);

            // ── 3. Vibrancy + Adaptive Apple Dark Glass Luminance ──
            const vec3 rgbToY = vec3(0.2126, 0.7152, 0.0722);
            float lum = dot(glassRgb, rgbToY);
            glassRgb = mix(vec3(lum), glassRgb, 1.28);

            // Gentle luminous dark-glass smoke keeps dark sections visible while protecting light-poster contrast
            float topGrad = 1.0 - clamp(pxV.y / uViewSize.y, 0.0, 1.0);
            vec3 frostedBase = mix(vec3(0.065, 0.078, 0.110), vec3(0.115, 0.130, 0.168), topGrad);
            float adaptiveAlpha = mix(0.20, 0.38, smoothstep(0.25, 0.85, lum));
            glassRgb = mix(glassRgb, frostedBase, adaptiveAlpha);

            // Subtle overhead glass dome sheen + internal light-bending caustic along curved outer bevel
            vec2 L = safeNorm(uLightDir);
            float nDotL = dot(n, L);
            glassRgb += vec3(0.055, 0.068, 0.095) * pow(topGrad, 2.0) * 0.65;
            glassRgb += (glassRgb * 0.55 + vec3(0.18, 0.22, 0.29)) * rimCurve * (0.28 + 0.30 * max(0.0, nDotL));

            // Apple iOS 26 luminous frosted selection pill at rest -> crystal clear liquid water droplet when pressed/dragged
            if (inOrb && uSearchSelected > 0.01) {
                glassRgb = mix(glassRgb, glassRgb * 1.15 + vec3(0.22, 0.08, 0.11), 0.36 * uSearchSelected);
            }
            if (dropMask > 0.01) {
                vec3 restPillRgb = mix(glassRgb * 1.24 + vec3(0.145, 0.160, 0.195), vec3(0.22, 0.24, 0.29), 0.24);
                vec3 pressedDropRgb = glassRgb * 1.10 + vec3(0.10, 0.14, 0.20);
                glassRgb = mix(glassRgb, mix(restPillRgb, pressedDropRgb, uDropPress), dropMask * mix(0.72, 0.42, uDropPress));
                glassRgb += vec3(0.075, 0.095, 0.130) * dropCurve * dropMask * (0.45 + 0.55 * uDropPress);
            }

            // ── 4. Razor-Crisp Gyro-Reactive Dual-Lobe Fresnel Specular Rim ──
            float outerSpec = 0.14
                + 0.82 * pow(max(0.0, nDotL), 1.8)
                + 0.48 * pow(max(0.0, -nDotL), 2.4);
            float rimStroke = smoothstep(1.65 * uDensity, 0.0, -sd);
            vec3 rimColor = mix(vec3(0.78, 0.88, 1.0), vec3(1.0), 0.72);
            glassRgb = mix(glassRgb, rimColor, clamp(rimStroke * outerSpec * 0.72, 0.0, 0.88));

            // Delicate top-edge highlight on resting pill -> bright liquid lens rim on press/drag
            if (dropMask > 0.01) {
                vec2 dN = safeNorm(gradSdRound(pxV - uDropCenter, uDropHalf, uDropRadius));
                float dDotL = dot(dN, L);
                float dropSpec = 0.18
                    + 0.76 * pow(max(0.0, dDotL), 1.7)
                    + 0.42 * pow(max(0.0, -dDotL), 2.3);
                float dropRim = smoothstep(mix(1.35, 1.9, uDropPress) * uDensity, 0.0, -sdDrop) * dropMask;
                float rimIntensity = mix(0.36, 0.86, uDropPress);
                glassRgb = mix(glassRgb, vec3(1.0), clamp(dropRim * dropSpec * rimIntensity, 0.0, 0.90));
            }

            // ── 5. Refracted & Crisp Tab Icons / Labels Composite ──
            if (uHasTabs > 0.5) {
                vec2 tabPx = mix(pxV, dropRefrTabPx, dropMask);
                vec2 tabDisp = dropCurve * dropMask * uDispersion * 0.55 * uDensity * radial;

                // Subtle contrast halo shadow behind icon/text strokes
                vec4 tabShadow = texture2D(u_TabsTex, pxToTabUv(tabPx - vec2(0.0, 1.3 * uDensity)));
                glassRgb = mix(glassRgb, vec3(0.0, 0.0, 0.0), clamp(tabShadow.a * 0.45, 0.0, 0.50));

                vec4 tabSample = sampleTabDisp(tabPx, tabDisp);
                float activeInkWeight = inOrb ? uSearchSelected : dropMask;

                vec3 inactiveInk = vec3(0.95, 0.97, 1.0);
                vec3 activeInk = vec3(1.0, 0.23, 0.27); // vibrant Apple-adapted SPYTube crimson
                vec3 inkColor = mix(inactiveInk, activeInk, clamp(activeInkWeight, 0.0, 1.0));
                // Preserve crisp subpixel dispersion tint along refracted droplet edges while keeping glyph solid
                vec3 tintedGlyph = mix(inkColor, tabSample.rgb * inkColor, clamp(dropCurve * dropMask * 0.65, 0.0, 0.65));

                float inkAlpha = clamp(tabSample.a * (0.92 + 0.08 * activeInkWeight), 0.0, 1.0);
                glassRgb = mix(glassRgb, tintedGlyph, inkAlpha);
            }

            gl_FragColor = vec4(clamp(glassRgb, 0.0, 1.0) * aa, aa);
        }
    """
}
