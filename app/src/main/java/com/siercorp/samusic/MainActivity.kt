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
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val genres: Set<String>,
    val folder: String,
    val uri: Uri
)

class MainActivity : Activity() {
    private var player: MediaPlayer? = null
    private var currentTrack: Track? = null
    private lateinit var list: LinearLayout
    private lateinit var genreBar: LinearLayout
    private lateinit var folderBar: LinearLayout
    private lateinit var nowPlaying: TextView
    private lateinit var searchInput: EditText
    private val tracks = mutableListOf<Track>()
    private var selectedGenre = "Todos"
    private var selectedFolder = "Todas"
    private val requestCodeAudio = 410

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        requestAudioAccess()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 16)
            setBackgroundColor(0xFF101018.toInt())
        }
        val brand = TextView(this).apply {
            text = "S.A.M.U.S.I.C."
            textSize = 27f
            setTextColor(0xFFCE8BFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Sua música, do seu jeito."
            textSize = 14f
            setTextColor(0xFFB8B8C8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 2, 0, 16)
        }
        nowPlaying = TextView(this).apply {
            text = "Escolha uma música para começar"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 12, 0, 12)
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(makeControl("⏮") { playRelative(-1) }, controlParams())
        controls.addView(makeControl("▶ / ⏸") { togglePlayback() }, controlParams())
        controls.addView(makeControl("⏭") { playRelative(1) }, controlParams())
        controls.addView(makeControl("↻ Atualizar") { loadTracks() }, controlParams())

        searchInput = EditText(this).apply {
            hint = "Pesquisar nas músicas do aparelho"
            setSingleLine(true)
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9292A3.toInt())
            setPadding(14, 8, 14, 8)
            setBackgroundColor(0xFF242432.toInt())
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderTracks() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }

        val folderHeading = sectionHeading("PASTAS DO APARELHO")
        folderBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val folderScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(folderBar)
        }

        val genreHeading = sectionHeading("GÊNEROS")
        genreBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val genreScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(genreBar)
        }

        val heading = sectionHeading("MINHAS MÚSICAS")
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(list)
        }

        root.addView(brand)
        root.addView(subtitle)
        root.addView(nowPlaying)
        root.addView(controls)
        root.addView(searchInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 14 })
        root.addView(folderHeading)
        root.addView(folderScroll)
        root.addView(genreHeading)
        root.addView(genreScroll)
        root.addView(heading)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun sectionHeading(label: String) = TextView(this).apply {
        text = label
        textSize = 13f
        setTextColor(0xFFCE8BFF.toInt())
        setPadding(0, 14, 0, 6)
    }

    private fun controlParams() = LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
    ).apply { marginEnd = 5 }

    private fun makeControl(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestCodeAudio && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadTracks()
        } else if (requestCode == requestCodeAudio) {
            Toast.makeText(this, "Permita o acesso aos áudios para mostrar suas músicas.", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadTracks() {
        tracks.clear()
        val genresByTrack = mutableMapOf<Long, MutableSet<String>>()
        contentResolver.query(
            MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME),
            null, null,
            "\${MediaStore.Audio.Genres.NAME} COLLATE NOCASE ASC"
        )?.use { genreCursor ->
            val idColumn = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
            val nameColumn = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
            while (genreCursor.moveToNext()) {
                val genreId = genreCursor.getLong(idColumn)
                val genreName = genreCursor.getString(nameColumn)?.trim().orEmpty()
                if (genreName.isBlank()) continue
                val membersUri = MediaStore.Audio.Genres.Members.getContentUri("external", genreId)
                contentResolver.query(
                    membersUri,
                    arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID),
                    null, null, null
                )?.use { memberCursor ->
                    val audioIdColumn = memberCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.AUDIO_ID)
                    while (memberCursor.moveToNext()) {
                        val audioId = memberCursor.getLong(audioIdColumn)
                        genresByTrack.getOrPut(audioId) { mutableSetOf() }.add(genreName)
                    }
                }
            }
        }

        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DATA
        )
        contentResolver.query(
            collection,
            projection,
            "\${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "\${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() } ?: "Faixa sem título"
                val artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: "Artista desconhecido"
                val path = cursor.getString(pathColumn).orEmpty()
                val folder = path.takeIf { it.isNotBlank() }?.let { File(it).parentFile?.name }
                    ?.takeIf { it.isNotBlank() } ?: "Pasta desconhecida"
                val foundGenres = genresByTrack[id]?.toSet().orEmpty()
                tracks.add(Track(id, title, artist, foundGenres, folder, ContentUris.withAppendedId(collection, id)))
            }
        }

        val availableGenres = tracks.flatMap { it.genres }.distinct()
        if (selectedGenre != "Todos" && selectedGenre !in availableGenres && selectedGenre != "Sem gênero") selectedGenre = "Todos"
        val availableFolders = tracks.map { it.folder }.distinct()
        if (selectedFolder != "Todas" && selectedFolder !in availableFolders) selectedFolder = "Todas"
        renderFolderFilters()
        renderGenreFilters()
        renderTracks()
        nowPlaying.text = if (tracks.isEmpty()) "Nenhuma música encontrada no aparelho"
            else "\${tracks.size} música(s) encontrada(s)"
    }

    private fun renderFolderFilters() {
        if (!::folderBar.isInitialized) return
        folderBar.removeAllViews()
        val names = tracks.map { it.folder }.distinct().sortedBy { it.lowercase() }
        val options = listOf("Todas") + names
        options.forEach { name ->
            val count = if (name == "Todas") tracks.size else tracks.count { it.folder == name }
            folderBar.addView(makeFilterChip("$name ($count)", selectedFolder == name) {
                selectedFolder = name
                renderFolderFilters()
                renderTracks()
            }, filterParams())
        }
    }

    private fun renderGenreFilters() {
        if (!::genreBar.isInitialized) return
        genreBar.removeAllViews()
        val names = tracks.flatMap { it.genres }.distinct().sortedBy { it.lowercase() }
        val options = listOf("Todos") + names + if (tracks.any { it.genres.isEmpty() }) listOf("Sem gênero") else emptyList()
        options.forEach { name ->
            val count = when (name) {
                "Todos" -> tracks.size
                "Sem gênero" -> tracks.count { it.genres.isEmpty() }
                else -> tracks.count { name in it.genres }
            }
            genreBar.addView(makeFilterChip("$name ($count)", selectedGenre == name) {
                selectedGenre = name
                renderGenreFilters()
                renderTracks()
            }, filterParams())
        }
    }

    private fun filterParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { marginEnd = 6 }

    private fun makeFilterChip(label: String, selected: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFD8C8E8.toInt())
            setBackgroundColor(if (selected) 0xFF7040A0.toInt() else 0xFF292434.toInt())
            setOnClickListener { action() }
        }

    private fun renderTracks() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        val filtered = tracks.filter { track ->
            val matchesGenre = when (selectedGenre) {
                "Todos" -> true
                "Sem gênero" -> track.genres.isEmpty()
                else -> selectedGenre in track.genres
            }
            val matchesFolder = selectedFolder == "Todas" || track.folder == selectedFolder
            matchesGenre && matchesFolder && (
                query.isBlank() ||
                    track.title.contains(query, ignoreCase = true) ||
                    track.artist.contains(query, ignoreCase = true) ||
                    track.genres.any { it.contains(query, ignoreCase = true) } ||
                    track.folder.contains(query, ignoreCase = true)
                )
        }
        if (filtered.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (tracks.isEmpty()) "Nenhuma música encontrada no aparelho."
                    else "Nenhuma música nesta pasta, gênero ou pesquisa."
                setTextColor(0xFFB8B8C8.toInt())
                setPadding(0, 12, 0, 12)
            })
            return
        }
        filtered.forEach { track ->
            val genreText = track.genres.takeIf { it.isNotEmpty() }?.joinToString(" • ") ?: "Sem gênero identificado"
            val item = Button(this).apply {
                text = "\${track.title}\n\${track.artist}\n\${track.folder} • $genreText"
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { play(track) }
            }
            list.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 5 })
        }
    }

    private fun play(track: Track) {
        try {
            player?.release()
            player = null
            currentTrack = track
            nowPlaying.text = "Carregando: \${track.title} — \${track.artist}"
            val newPlayer = MediaPlayer()
            player = newPlayer
            newPlayer.setOnPreparedListener { prepared ->
                if (player === prepared) {
                    prepared.start()
                    nowPlaying.text = "Tocando agora: \${track.title} — \${track.artist}"
                }
            }
            newPlayer.setOnCompletionListener { playRelative(1) }
            newPlayer.setOnErrorListener { _, _, _ ->
                Toast.makeText(this, "Não foi possível reproduzir este arquivo.", Toast.LENGTH_SHORT).show()
                nowPlaying.text = "Erro ao reproduzir: \${track.title}"
                true
            }
            newPlayer.setDataSource(this, track.uri)
            newPlayer.prepareAsync()
        } catch (_: Exception) {
            player?.release()
            player = null
            Toast.makeText(this, "Erro ao abrir a música.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePlayback() {
        val p = player
        if (p == null) {
            Toast.makeText(this, "Escolha uma música na lista.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            if (p.isPlaying) {
                p.pause()
                nowPlaying.text = currentTrack?.let { "Pausado: \${it.title} — \${it.artist}" } ?: "Pausado"
            } else {
                p.start()
                currentTrack?.let { nowPlaying.text = "Tocando agora: \${it.title} — \${it.artist}" }
            }
        } catch (_: IllegalStateException) {
            Toast.makeText(this, "Aguarde a música carregar.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playRelative(direction: Int) {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "Nenhuma música disponível.", Toast.LENGTH_SHORT).show()
            return
        }
        val currentIndex = tracks.indexOfFirst { it.id == currentTrack?.id }
        val nextIndex = if (currentIndex < 0) 0 else (currentIndex + direction + tracks.size) % tracks.size
        play(tracks[nextIndex])
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
