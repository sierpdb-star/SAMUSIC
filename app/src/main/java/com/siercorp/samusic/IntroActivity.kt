package com.siercorp.samusic

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView
import java.io.File
import java.io.FileOutputStream

class IntroActivity : Activity() {
    private var leaving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        val video = VideoView(this)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(video, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        })

        try {
            // VideoView não resolve de forma confiável file:///android_asset.
            // Copia o MP4 empacotado para o cache e reproduz pelo caminho local.
            val introFile = File(cacheDir, "samusic_intro.mp4")
            assets.open("YouCut_20261222_163056384.mp4").use { input ->
                FileOutputStream(introFile, false).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            if (!introFile.exists() || introFile.length() == 0L) {
                openLibrary()
                return
            }

            video.setOnCompletionListener { openLibrary() }
            video.setOnErrorListener { _, _, _ ->
                openLibrary()
                true
            }
            video.setOnPreparedListener { player ->
                player.isLooping = false
                video.start()
            }
            video.setVideoPath(introFile.absolutePath)
        } catch (_: Exception) {
            openLibrary()
        }
    }

    private fun openLibrary() {
        if (leaving || isFinishing) return
        leaving = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
