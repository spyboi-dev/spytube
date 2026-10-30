package com.spytube.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class CinefyPlayerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forwardIntent = Intent(this, PlayerActivity::class.java).apply {
            intent.extras?.let { putExtras(it) }
        }
        startActivity(forwardIntent)
        finish()
    }
}
