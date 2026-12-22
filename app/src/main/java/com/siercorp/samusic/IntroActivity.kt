package com.siercorp.samusic

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView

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

        video.setVideoURI(Uri.parse("file:///android_asset/YouCut_20261222_163056384.mp4"))
        video.setOnCompletionListener { openLibrary() }
        video.setOnErrorListener { _, _, _ ->
            openLibrary()
            true
        }
        video.setOnPreparedListener { player ->
            player.isLooping = false
            video.start()
        }
    }

    private fun openLibrary() {
        if (leaving || isFinishing) return
        leaving = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}