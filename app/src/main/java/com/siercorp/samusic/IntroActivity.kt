package com.siercorp.samusic

import android.app.Activity
import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import java.util.concurrent.atomic.AtomicBoolean

class IntroActivity : Activity(), SurfaceHolder.Callback {
    private var player: MediaPlayer? = null
    private val leaving = AtomicBoolean(false)
    private var prepared = false
    private var surfaceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        val surface = SurfaceView(this)
        surface.holder.addCallback(this)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(surface, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        })
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        startIntro(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
    }

    private fun startIntro(holder: SurfaceHolder) {
        if (player != null || isFinishing || leaving.get()) return
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setDisplay(holder)
            mp.setOnPreparedListener {
                prepared = true
                if (surfaceReady && !isFinishing && !leaving.get()) {
                    it.isLooping = false
                    it.start()
                }
            }
            mp.setOnCompletionListener { openLibrary() }
            mp.setOnErrorListener { _, _, _ ->
                openLibrary()
                true
            }
            assets.openFd("YouCut_20261222_163056384.mp4").use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.setScreenOnWhilePlaying(true)
            mp.prepareAsync()
        } catch (_: Exception) {
            openLibrary()
        }
    }

    private fun openLibrary() {
        if (!leaving.compareAndSet(false, true) || isFinishing) return
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        super.onDestroy()
    }
}
