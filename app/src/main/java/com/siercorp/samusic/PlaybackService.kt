package com.siercorp.samusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.database.Cursor
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.service.media.MediaBrowserService
import android.content.ContentUris
import android.content.pm.PackageManager
import android.Manifest
import android.media.browse.MediaBrowser
import android.media.MediaDescription
import android.media.MediaMetadata

class PlaybackService : MediaBrowserService() {
    companion object {
        const val ACTION_PLAY = "com.siercorp.samusic.PLAY"
        const val ACTION_TOGGLE = "com.siercorp.samusic.TOGGLE"
        const val ACTION_NEXT = "com.siercorp.samusic.NEXT"
        const val ACTION_PREVIOUS = "com.siercorp.samusic.PREVIOUS"
        const val ACTION_TRACK_CHANGED = "com.siercorp.samusic.TRACK_CHANGED"
        const val EXTRA_URIS = "queue_uris"
        const val EXTRA_TITLES = "queue_titles"
        const val EXTRA_ARTISTS = "queue_artists"
        const val EXTRA_INDEX = "queue_index"
        const val EXTRA_MODE = "playback_mode"
        const val ACTION_SET_MODE = "com.siercorp.samusic.SET_MODE"
        const val ACTION_RANDOM = "com.siercorp.samusic.RANDOM"
        const val ACTION_REMOVE_TRACKS = "com.siercorp.samusic.REMOVE_TRACKS"
        const val EXTRA_REMOVE_URIS = "remove_track_uris"
        private const val CHANNEL_ID = "samusic_playback"
        private const val NOTIFICATION_ID = 3107
        private const val ROOT_ID = "samusic_root"
    }

    private data class Song(val uri: String, val title: String, val artist: String, val album: String)

    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var uris = arrayListOf<String>()
    private var titles = arrayListOf<String>()
    private var artists = arrayListOf<String>()
    private var index = 0
    private var mode = "ALL"
    private var repeatOneCount = 0
    private var order = mutableListOf<Int>()
    private var orderPosition = 0
    private var prepared = false
    private var albumArt: android.graphics.Bitmap? = null
    private lateinit var audioManager: AudioManager
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                player?.setVolume(1f, 1f)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePlayback()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && player?.isPlaying == true
                pausePlayback()
                if (change == AudioManager.AUDIOFOCUS_LOSS) abandonAudioFocus()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.2f, 0.2f)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createChannel()
        session = MediaSession(this, "SAMUSIC").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumePlayback()
                override fun onPause() = pausePlayback()
                override fun onSkipToNext() = skip(1)
                override fun onSkipToPrevious() = skip(-1)
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (!mediaId.isNullOrBlank()) playCatalogItem(mediaId)
                }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    val found = readLibrary().filter {
                        query.isNullOrBlank() || it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
                    }
                    if (found.isNotEmpty()) playCatalog(found, 0)
                }
                override fun onStop() = stopPlayback()
            })
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            isActive = true
        }
        setSessionToken(session!!.sessionToken)
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot {
        return BrowserRoot(ROOT_ID, null)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        if (parentId != ROOT_ID) {
            result.sendResult(mutableListOf())
            return
        }
        val songs = readLibrary()
        val items = songs.map { song ->
            val description = MediaDescription.Builder()
                .setMediaId(song.uri)
                .setTitle(song.title)
                .setSubtitle(song.artist)
                .setDescription(song.album)
                .build()
            MediaBrowser.MediaItem(description, MediaBrowser.MediaItem.FLAG_PLAYABLE)
        }.toMutableList()
        result.sendResult(items)
    }

    private fun readLibrary(): List<Song> {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val songs = mutableListOf<Song>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        try {
            contentResolver.query(collection, projection, selection, null, sort)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id).toString()
                    songs.add(Song(uri, cursor.getString(titleCol) ?: "Faixa sem título",
                        cursor.getString(artistCol) ?: "Artista desconhecido",
                        cursor.getString(albumCol) ?: "Álbum desconhecido"))
                }
            }
        } catch (_: SecurityException) { }
        return songs
    }

    private fun playCatalogItem(mediaId: String) {
        val songs = readLibrary()
        val selected = songs.indexOfFirst { it.uri == mediaId }
        if (selected >= 0) playCatalog(songs, selected)
    }

    private fun playCatalog(songs: List<Song>, selected: Int) {
        uris = ArrayList(songs.map { it.uri })
        titles = ArrayList(songs.map { it.title })
        artists = ArrayList(songs.map { it.artist })
        index = selected.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
        mode = getSharedPreferences("samusic_library", MODE_PRIVATE).getString("playback_mode", "ALL") ?: "ALL"
        repeatOneCount = 0
        rebuildOrder()
        startForeground(NOTIFICATION_ID, buildNotification())
        playCurrent()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                uris = intent.getStringArrayListExtra(EXTRA_URIS) ?: arrayListOf()
                titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
                artists = intent.getStringArrayListExtra(EXTRA_ARTISTS) ?: arrayListOf()
                index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (uris.size - 1).coerceAtLeast(0))
                mode = intent.getStringExtra(EXTRA_MODE) ?: mode
                repeatOneCount = 0
                rebuildOrder()
                startForeground(NOTIFICATION_ID, buildNotification())
                playCurrent()
            }
            ACTION_TOGGLE -> if (player?.isPlaying == true) pausePlayback() else resumePlayback()
            ACTION_SET_MODE, ACTION_RANDOM -> {
                mode = intent.getStringExtra(EXTRA_MODE) ?: if (intent.action == ACTION_RANDOM) "ALEATÓRIO" else mode
                repeatOneCount = 0
                rebuildOrder()
                getSharedPreferences("samusic_library", MODE_PRIVATE).edit().putString("playback_mode", mode).apply()
                updateNotification()
            }
            ACTION_NEXT -> skip(1)
            ACTION_PREVIOUS -> skip(-1)
            ACTION_REMOVE_TRACKS -> removeTracksFromQueue(
                intent.getStringArrayListExtra(EXTRA_REMOVE_URIS)?.toSet().orEmpty()
            )
        }
        return START_NOT_STICKY
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        @Suppress("DEPRECATION")
        val result = audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    @Suppress("DEPRECATION")
    private fun abandonAudioFocus() {
        try { audioManager.abandonAudioFocus(focusListener) } catch (_: Exception) { }
        hasAudioFocus = false
    }

    private fun playCurrent() {
        if (uris.isEmpty()) { stopPlayback(); return }
        getSharedPreferences("samusic_library", MODE_PRIVATE).edit().putInt("android_auto_index", index).apply()
        if (!requestAudioFocus()) {
            android.widget.Toast.makeText(this, "Não foi possível obter o áudio do aparelho.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        sendBroadcast(Intent(ACTION_TRACK_CHANGED).apply {
            setPackage(packageName)
            putExtra(PlayerActivity.EXTRA_URI, uris.getOrNull(index) ?: "")
            putExtra(PlayerActivity.EXTRA_TITLE, titles.getOrNull(index) ?: "SAMUSIC")
            putExtra(PlayerActivity.EXTRA_ARTIST, artists.getOrNull(index) ?: "Sua música")
        })
        player?.release()
        prepared = false
        albumArt = try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, Uri.parse(uris[index]))
            val bytes = retriever.embeddedPicture
            retriever.release()
            if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
        } catch (_: Exception) { null }
        player = MediaPlayer().apply {
            setAudioStreamType(AudioManager.STREAM_MUSIC)
            setOnPreparedListener {
                prepared = true
                it.start()
                updateSession(PlaybackState.STATE_PLAYING)
                updateNotification()
            }
            setOnCompletionListener {
                when (mode) {
                    "1×" -> playCurrent()
                    "EVER", "ALL", "ALEATÓRIO" -> skip(1)
                    else -> skip(1)
                }
            }
            setOnErrorListener { _, _, _ -> stopPlayback(); true }
            try {
                setDataSource(this@PlaybackService, Uri.parse(uris[index]))
                prepareAsync()
            } catch (_: Exception) { stopPlayback() }
        }
        updateSession(PlaybackState.STATE_BUFFERING)
        updateNotification()
    }

    private fun resumePlayback() {
        if (!requestAudioFocus()) return
        if (player == null) {
            if (uris.isEmpty() && !restoreSavedQueue()) {
                val library = readLibrary()
                if (library.isEmpty()) return
                playCatalog(library, 0)
                return
            }
            if (uris.isNotEmpty()) {
                startForeground(NOTIFICATION_ID, buildNotification())
                playCurrent()
            }
            return
        }
        try { if (prepared && player?.isPlaying != true) player?.start() } catch (_: Exception) { }
        updateSession(PlaybackState.STATE_PLAYING)
        updateNotification()
    }

    private fun restoreSavedQueue(): Boolean {
        val preferences = getSharedPreferences("samusic_library", MODE_PRIVATE)
        val encoded = preferences.getString("android_auto_queue", null) ?: return false
        val saved = try { org.json.JSONArray(encoded) } catch (_: Exception) { return false }
        if (saved.length() == 0) return false
        val library = readLibrary().associateBy { it.uri }
        val restored = (0 until saved.length()).mapNotNull { position -> library[saved.optString(position)] }
        if (restored.isEmpty()) return false
        uris = ArrayList(restored.map { it.uri })
        titles = ArrayList(restored.map { it.title })
        artists = ArrayList(restored.map { it.artist })
        index = preferences.getInt("android_auto_index", 0).coerceIn(0, uris.lastIndex)
        mode = preferences.getString("playback_mode", "ALL") ?: "ALL"
        rebuildOrder()
        return true
    }

    private fun pausePlayback() {
        try { if (player?.isPlaying == true) player?.pause() } catch (_: Exception) { }
        updateSession(PlaybackState.STATE_PAUSED)
        updateNotification()
    }

    private fun rebuildOrder() {
        order = uris.indices.toMutableList()
        if (mode == "ALEATÓRIO" && order.size > 1) {
            order.remove(index); order.shuffle(); order.add(0, index)
        }
        orderPosition = order.indexOf(index).coerceAtLeast(0)
    }

    private fun skip(delta: Int) {
        if (uris.isEmpty()) return
        if (order.isEmpty()) rebuildOrder()
        val nextPosition = orderPosition + delta
        if (nextPosition !in order.indices) {
            if (mode == "EVER") {
                orderPosition = if (delta > 0) 0 else order.lastIndex
            } else {
                if (delta > 0) {
                    stopPlayback()
                    return
                }
                orderPosition = order.lastIndex
            }
        } else orderPosition = nextPosition
        index = order[orderPosition]
        repeatOneCount = 0
        playCurrent()
    }

    private fun removeTracksFromQueue(removedUris: Set<String>) {
        if (removedUris.isEmpty() || uris.isEmpty()) return
        val currentUri = uris.getOrNull(index)
        if (currentUri != null && currentUri in removedUris) {
            uris.clear()
            titles.clear()
            artists.clear()
            order.clear()
            index = 0
            stopPlayback()
            return
        }
        val keptIndices = uris.indices.filter { uris[it] !in removedUris }
        if (keptIndices.isEmpty()) {
            uris.clear()
            titles.clear()
            artists.clear()
            order.clear()
            index = 0
            stopPlayback()
            return
        }
        val currentOldIndex = index
        uris = ArrayList(keptIndices.map { uris[it] })
        titles = ArrayList(keptIndices.map { titles.getOrElse(it) { "Faixa sem título" } })
        artists = ArrayList(keptIndices.map { artists.getOrElse(it) { "Artista desconhecido" } })
        index = keptIndices.indexOf(currentOldIndex).coerceAtLeast(0)
        rebuildOrder()
        updateSession(if (player?.isPlaying == true) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
        updateNotification()
    }

    private fun stopPlayback() {
        try { player?.stop() } catch (_: Exception) { }
        player?.release(); player = null; prepared = false
        session?.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_STOPPED, 0L, 0f).build())
        stopForeground(STOP_FOREGROUND_REMOVE)
        abandonAudioFocus()
        stopSelf()
    }

    private fun updateSession(state: Int) {
        session?.apply {
            setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, titles.getOrNull(index) ?: "SAMUSIC")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artists.getOrNull(index) ?: "Sua música")
                .apply { albumArt?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it); putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
                .build())
            val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
            setPlaybackState(PlaybackState.Builder().setActions(actions)
                .setState(state, player?.currentPosition?.toLong() ?: 0L, if (state == PlaybackState.STATE_PLAYING) 1f else 0f).build())
            isActive = true
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URI, uris.getOrNull(index) ?: "")
            putExtra(PlayerActivity.EXTRA_TITLE, titles.getOrNull(index) ?: "SAMUSIC")
            putExtra(PlayerActivity.EXTRA_ARTIST, artists.getOrNull(index) ?: "Sua música")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val open = PendingIntent.getActivity(this, 1, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val prev = actionIntent(ACTION_PREVIOUS, 2)
        val toggle = actionIntent(ACTION_TOGGLE, 3)
        val next = actionIntent(ACTION_NEXT, 4)
        val playing = player?.isPlaying == true
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(titles.getOrNull(index) ?: "SAMUSIC")
            .setContentText(artists.getOrNull(index) ?: "Reprodução de música")
            .setLargeIcon(albumArt).setContentIntent(open).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(playing)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, "Anterior", prev).build())
            .addAction(Notification.Action.Builder(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (playing) "Pausar" else "Continuar", toggle).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, "Próxima", next).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun actionIntent(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun updateNotification() {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Reprodução SAMUSIC", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Controles de música na barra de notificações"
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        player?.release(); player = null
        abandonAudioFocus()
        session?.release(); session = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)
}
