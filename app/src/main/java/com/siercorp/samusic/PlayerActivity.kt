package com.siercorp.samusic

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_URI = "player_uri"
        const val EXTRA_TITLE = "player_title"
        const val EXTRA_ARTIST = "player_artist"
    }

    private lateinit var art: ImageView
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView

    private val trackChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != PlaybackService.ACTION_TRACK_CHANGED) return
            showTrack(intent.getStringExtra(EXTRA_URI).orEmpty(),
                intent.getStringExtra(EXTRA_TITLE) ?: "SAMUSIC",
                intent.getStringExtra(EXTRA_ARTIST) ?: "Sua música")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 28)
            setBackgroundColor(0xFF101018.toInt())
        }
        art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF08060D.toInt())
            contentDescription = "Capa da música ou identidade visual do SAMUSIC"
        }
        root.addView(art, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { bottomMargin = 28 })
        titleView = TextView(this).apply {
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            maxLines = 2
        }
        root.addView(titleView)
        artistView = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(0xFFCEB9DF.toInt())
            setPadding(0, 8, 0, 30)
        }
        root.addView(artistView)
        val modeControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf("↻¹" to "1×", "∞" to "EVER", "↻" to "ALL", "⤮" to "ALEATÓRIO").forEach { (symbol, mode) ->
            val modeButton = control(symbol) {
                if (mode == "ALEATÓRIO") {
                    val prefs = getSharedPreferences("samusic_library", MODE_PRIVATE)
                    val active = prefs.getString("playback_mode", "ALL") == "ALEATÓRIO"
                    val nextMode = if (active) "ALL" else "ALEATÓRIO"
                    prefs.edit().putString("playback_mode", nextMode).apply()
                    sendModeAction(nextMode)
                } else {
                    getSharedPreferences("samusic_library", MODE_PRIVATE).edit().putString("playback_mode", mode).apply()
                    sendModeAction(mode)
                }
                refreshModeButtons(modeControls)
            }
            modeButton.tag = mode
            modeControls.addView(modeButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
        refreshModeButtons(modeControls)
        root.addView(modeControls)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(control("⏮") { sendPlaybackAction(PlaybackService.ACTION_PREVIOUS) },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(control("▶ / ⏸") { sendPlaybackAction(PlaybackService.ACTION_TOGGLE) },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        controls.addView(control("⏭") { sendPlaybackAction(PlaybackService.ACTION_NEXT) },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(controls)
        root.addView(control("Fechar") { finish() }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 })
        setContentView(root)
        showTrack(intent.getStringExtra(EXTRA_URI).orEmpty(),
            intent.getStringExtra(EXTRA_TITLE) ?: "SAMUSIC",
            intent.getStringExtra(EXTRA_ARTIST) ?: "Sua música")
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(PlaybackService.ACTION_TRACK_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(trackChangedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(trackChangedReceiver, filter)
        }
    }

    override fun onStop() {
        try { unregisterReceiver(trackChangedReceiver) } catch (_: IllegalArgumentException) { }
        super.onStop()
    }

    private fun showTrack(uri: String, title: String, artist: String) {
        titleView.text = title
        artistView.text = artist
        art.scaleType = ImageView.ScaleType.CENTER_CROP
        art.setImageResource(R.drawable.samusic_launcher)
        if (uri.isBlank()) return
        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, Uri.parse(uri))
            val bytes = retriever.embeddedPicture
            val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            if (bitmap != null) {
                art.scaleType = ImageView.ScaleType.FIT_CENTER
                art.setImageBitmap(bitmap)
            }
        } catch (_: Exception) {
            art.scaleType = ImageView.ScaleType.CENTER_CROP
            art.setImageResource(R.drawable.samusic_launcher)
        } finally {
            try { retriever?.release() } catch (_: Exception) { }
        }
    }

    private fun refreshModeButtons(container: LinearLayout) {
        val activeMode = getSharedPreferences("samusic_library", MODE_PRIVATE)
            .getString("playback_mode", "ALL") ?: "ALL"
        for (i in 0 until container.childCount) {
            val button = container.getChildAt(i) as? Button ?: continue
            val selected = button.tag?.toString() == activeMode
            button.alpha = if (selected) 1f else 0.55f
            button.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (selected) 0xFF7040A0.toInt() else 0xFF292434.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(if (selected) 2 else 1), 0xFFB64DFF.toInt())
            }
        }
    }

    private fun control(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF673AB7.toInt(), 0xFF9C4DCC.toInt(), 0xFFCE8BFF.toInt())
        ).apply { cornerRadius = 28f }
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (resources.displayMetrics.density * value).toInt()

    private fun sendModeAction(mode: String) {
        val intent = Intent(this, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_SET_MODE)
            .putExtra(PlaybackService.EXTRA_MODE, mode)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun sendRandomPlayback() {
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = PlaybackService.ACTION_RANDOM
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun sendPlaybackAction(action: String) {
        val serviceIntent = Intent(this, PlaybackService::class.java).setAction(action)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
    }
}
