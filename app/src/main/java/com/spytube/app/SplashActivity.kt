package com.spytube.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.spytube.app.models.ContentPreloader
import com.spytube.app.ui.theme.SystemUiHelper

class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var dataReady = false
    private var minTimeElapsed = false
    private var launched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        super.onCreate(savedInstanceState)

        SystemUiHelper.hideStatusBar(window)
        WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.navigationBars())

        setContentView(R.layout.activity_splash)

        val logo = findViewById<ImageView>(R.id.splash_logo)
        val progress = findViewById<ProgressBar>(R.id.splash_progress)
        val reducedMotion = Settings.Global.getFloat(
            contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) == 0f

        if (reducedMotion) {
            logo.alpha = 1f
        } else {
            logo.scaleX = 0.92f
            logo.scaleY = 0.92f
            logo.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(550)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (!launched && !isFinishing && !isDestroyed) {
                            progress.visibility = View.VISIBLE
                            progress.alpha = 0f
                            progress.animate().alpha(1f).setDuration(200).start()
                        }
                    }
                })
                .start()
        }

        ContentPreloader.preload(this) {
            runOnUiThread {
                dataReady = true
                tryLaunch()
            }
        }

        val minDisplayMs = if (reducedMotion) 300L else 900L
        handler.postDelayed({
            minTimeElapsed = true
            tryLaunch()
        }, minDisplayMs)

        // Hard cap: never hold the user on the splash for slow networks.
        handler.postDelayed({
            dataReady = true
            minTimeElapsed = true
            tryLaunch()
        }, 1600L)
    }

    private fun tryLaunch() {
        if (launched || isFinishing || isDestroyed) return
        if (!dataReady || !minTimeElapsed) return
        launched = true

        val intent = Intent(this, MainActivity::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val options = ActivityOptions.makeCustomAnimation(
                this, android.R.anim.fade_in, android.R.anim.fade_out
            )
            startActivity(intent, options.toBundle())
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                android.R.anim.fade_in,
                android.R.anim.fade_out
            )
        } else {
            startActivity(intent)
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
