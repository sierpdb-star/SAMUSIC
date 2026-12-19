package com.siercorp.samusic

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

data class Track(val id: Long, val title: String, val artist: String, val uri: Uri)

class MainActivity : Activity() {
    private var player: MediaPlayer? = null
    private var currentTrack: Track? = null
    private lateinit var list: LinearLayout
    private lateinit var nowPlaying: TextView
    private val tracks = mutableListOf<Track>()
    private val requestCodeAudio = 410

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        requestAudioAccess()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 20)
            setBackgroundColor(0xFF101018.toInt())
        }
        val brand = TextView(this).apply {
            text = "S.A.M.U.S.I.C."
            textSize = 28f
            setTextColor(0xFFCE8BFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Sua música, do seu jeito."
            textSize = 14f
            setTextColor(0xFFB8B8C8.toInt())
            gravity = Gravity.CENTER
        }
        nowPlaying = TextView(this).apply {
            text = "Escolha uma música para começar"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 28, 0, 12)
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val playPause = Button(this).apply {
            text = "Pausar / Continuar"
            setOnClickListener {
                val p = player
                if (p == null) {
                    Toast.makeText(this@MainActivity, "Escolha uma música na lista", Toast.LENGTH_SHORT).show()
                } else if (p.isPlaying) p.pause() else p.start()
            }
        }
        val refresh = Button(this).apply {
            text = "Atualizar músicas"
            setOnClickListener { loadTracks() }
        }
        controls.addView(playPause, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(refresh, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val heading = TextView(this).apply {
            text = "MINHAS MÚSICAS"
            textSize = 13f
            setTextColor(0xFFCE8BFF.toInt())
            setPadding(0, 24, 0, 12)
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(brand)
        root.addView(subtitle)
        root.addView(nowPlaying)
        root.addView(controls)
        root.addView(heading)
        root.addView(list)
        setContentView(root)
    }

    private fun requestAudioAccess() {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            loadTracks()
        } else {
            requestPermissions(arrayOf(permission), requestCodeAudio)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestCodeAudio && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadTracks()
        } else {
            Toast.makeText(this, "Permita o acesso aos áudios para mostrar suas músicas.", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadTracks() {
        tracks.clear()
        list.removeAllViews()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() } ?: "Faixa sem título"
                val artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: "Artista desconhecido"
                tracks.add(Track(id, title, artist, ContentUris.withAppendedId(collection, id)))
            }
        }
        if (tracks.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Nenhuma música encontrada no aparelho."
                setTextColor(0xFFB8B8C8.toInt())
                setPadding(0, 12, 0, 12)
            })
        } else {
            tracks.forEach { track ->
                val item = Button(this).apply {
                    text = "${track.title}\n${track.artist}"
                    isAllCaps = false
                    setOnClickListener { play(track) }
                }
                list.addView(item, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 6 })
            }
        }
    }

    private fun play(track: Track) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setDataSource(this@MainActivity, track.uri)
                setOnPreparedListener {
                    it.start()
                    currentTrack = track
                    nowPlaying.text = "Tocando agora: ${track.title} — ${track.artist}"
                }
                setOnErrorListener { _, _, _ ->
                    Toast.makeText(this@MainActivity, "Não foi possível reproduzir este arquivo.", Toast.LENGTH_SHORT).show()
                    true
                }
                prepareAsync()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Erro ao abrir a música.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
