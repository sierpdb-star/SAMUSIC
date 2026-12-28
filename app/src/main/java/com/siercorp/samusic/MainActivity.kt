package com.siercorp.samusic

import android.Manifest
import android.app.Activity
import java.net.URLEncoder
import java.net.URL
import java.net.HttpURLConnection
import org.json.JSONObject
import android.os.Environment
import android.app.DownloadManager
import android.app.AlertDialog
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.content.ContentUris
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.Toast
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ImageView
import android.graphics.BitmapFactory
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import com.mzgs.ffmpegx.FFmpeg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val genres: Set<String>,
    val folder: String,
    val uri: Uri,
    val album: String = "Álbum desconhecido",
    val isMusic: Boolean = true
)

class MainActivity : Activity() {
    private var currentTrack: Track? = null
    private lateinit var list: LinearLayout
    private lateinit var homeList: LinearLayout
    private var libraryDialog: android.app.Dialog? = null
    private var pagePlayerTitle: TextView? = null
    private var pageSearchInput: EditText? = null
    private val pageModeButtons = mutableListOf<TextView>()
    private lateinit var genreBar: LinearLayout
    private lateinit var folderBar: LinearLayout
    private lateinit var libraryBar: LinearLayout
    private lateinit var librarySubBar: LinearLayout
    private lateinit var listHeading: TextView
    private lateinit var nowPlaying: TextView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniArt: ImageView
    private lateinit var miniPanel: LinearLayout
    private lateinit var playbackModeBar: LinearLayout
    private var playbackMode = "ALL"
    private var visibleTracks = mutableListOf<Track>()
    private lateinit var searchInput: EditText
    private lateinit var greeting: TextView
    private lateinit var profileAvatar: ImageView
    private val requestCodeProfilePhoto = 413
    private val artworkExecutor = Executors.newSingleThreadExecutor()
    private val tracks = mutableListOf<Track>()
    private var selectedGenre = "Todos"
    private var selectedFolder = "Todas as músicas"
    private var libraryMode = "Minhas músicas"
    private var selectedArtist = "Todos"
    private var selectedAlbum = "Todos"
    private var selectedPlaylist = ""
    private val prefs by lazy { getSharedPreferences("samusic_library", MODE_PRIVATE) }
    private fun customFolders() = prefs.getStringSet("custom_folders", emptySet()).orEmpty().toMutableSet()
    private fun folderMap() = JSONObject(prefs.getString("folder_assignments", "{}") ?: "{}")
    private fun genreMap() = JSONObject(prefs.getString("genre_assignments", "{}") ?: "{}")
    private fun metadataMap() = JSONObject(prefs.getString("track_metadata", "{}") ?: "{}")
    private fun trackMetadata(track: Track): JSONObject = metadataMap().optJSONObject(track.uri.toString()) ?: JSONObject()
    private fun metadataValue(track: Track, key: String, fallback: String = ""): String =
        trackMetadata(track).optString(key, fallback).takeIf { it.isNotBlank() } ?: fallback
    private fun displayedArtist(track: Track): String {
        val singer = metadataValue(track, "singer", track.artist)
        val band = metadataValue(track, "band")
        return listOf(singer, band).filter { it.isNotBlank() && !it.equals("Não informado", true) }.distinct().joinToString(" • ")
            .ifBlank { track.artist }
    }
    private fun effectiveFolder(t: Track) = folderMap().optString(t.uri.toString(), t.folder)
    private fun effectiveGenres(t: Track): Set<String> {
        val assigned = genreMap().optString(t.uri.toString()).ifBlank { metadataValue(t, "genre") }
        return if (assigned.isNotBlank()) setOf(assigned) else t.genres
    }
    private val requestCodeAudio = 410
    private val requestCodeVideoToMp3 = 514
    private val requestCodeWhatsApp = 511
    private var importedId = -1L
    private val importQueue = ArrayDeque<Triple<Uri, String, String>>()
    private var pendingTransfer: Triple<Uri, String, String>? = null
    private val requestCodeSaveAudio = 512
    private val requestCodeTrash = 513
    private val requestCodeVideoFolder = 515
    private var pendingVideoUri: Uri? = null
    private val selectedForTrash = linkedSetOf<String>()
    private var selectionMode = false
    private var pendingTrashUris = emptyList<String>()
    private var pendingTrashBinRefresh = false
    private var trashDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (prefs.getString("profile_name", null).equals("Fulano", ignoreCase = true)) {
            prefs.edit().putString("profile_name", "Perfil").apply()
        }
        buildScreen()
        requestAudioAccess()
        handleAuthCallback(intent)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24 + dp(26), 20, 16)
            setBackgroundColor(0xFF101018.toInt())
        }
        val brandHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        brandHeader.addView(TextView(this).apply {
            text = "S.A.M.U.S.I.C"
            textSize = 21f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(0xFFCE55FF.toInt())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sierLogoBytes = android.util.Base64.decode(
            assets.open("sier_corp_logo.webp.b64").bufferedReader().use { it.readText() },
            android.util.Base64.DEFAULT
        )
        brandHeader.addView(ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeByteArray(sierLogoBytes, 0, sierLogoBytes.size))
            contentDescription = "SIER CORP"
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(dp(64), dp(52)))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        greeting = TextView(this).apply {
            val profileName = prefs.getString("profile_name", "Perfil") ?: "Perfil"
            text = profileName
            textSize = 16f
            setTextColor(0xFFF4E9FF.toInt())
            maxLines = 1
        }
        profileAvatar = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0xFF21132F.toInt())
                setStroke(dp(2), 0xFFB34DFF.toInt())
            }
            clipToOutline = true
            setPadding(dp(2), dp(2), dp(2), dp(2))
            setOnClickListener { showProfileSettings() }
        }
        header.addView(profileAvatar)
        loadProfilePhoto()
        header.addView(greeting, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(10)
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(topIcon(android.R.drawable.ic_popup_sync, "Atualizar") { loadTracks() })
        actions.addView(topIcon(android.R.drawable.ic_menu_save, "Baixar músicas da nuvem") {
            startActivity(Intent(this, CloudActivity::class.java))
        })
        actions.addView(topIcon(android.R.drawable.ic_menu_upload, "Enviar músicas para a nuvem") {
            AlertDialog.Builder(this).setTitle("Enviar para a nuvem")
                .setMessage("A seleção e o envio de músicas para a nuvem ainda não estão conectados. O botão será ativado para envio assim que a área de publicação e autorização estiver pronta.")
                .setPositiveButton("Entendi", null).create().also { dialog -> dialog.show(); dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt())); dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt()) }
        })
        actions.addView(topIcon(android.R.drawable.ic_menu_search, "Pesquisar") {
            searchInput.visibility = if (searchInput.visibility == android.view.View.VISIBLE) android.view.View.GONE else android.view.View.VISIBLE
            if (searchInput.visibility == android.view.View.VISIBLE) {
                searchInput.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showSoftInput(searchInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        })
        actions.addView(topIcon(android.R.drawable.ic_popup_reminder, "Notificações") {
            AlertDialog.Builder(this).setTitle("Notificações")
                .setMessage("Você verá aqui avisos sobre atualizações e novidades do SAMUSIC.")
                .setPositiveButton("Entendi", null).create().also { dialog -> dialog.show(); dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt())); dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt()) }
        })
        actions.addView(topIcon(android.R.drawable.ic_menu_preferences, "Configurações") { showSettings() })
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        actionRow.addView(topIcon(android.R.drawable.ic_menu_delete, "Lixeira") { showTrashBin() })
        actionRow.addView(actions, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nowPlaying = TextView(this).apply {
            text = "Escolha uma música para começar"
            textSize = 13f
            setTextColor(0xFFCEB9DF.toInt())
            setPadding(0, 8, 0, 8)
        }
        val importRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val actionButtonParams = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
            marginStart = dp(3); marginEnd = dp(3)
        }
        importRow.addView(makeControl("＋ Gênero") { createGenreFolder() }, actionButtonParams)
        importRow.addView(makeControl("＋ Criar playlist") { createPlaylist() }, actionButtonParams)
        importRow.addView(makeControl("＋ Importar música") { showImportOptions() }, actionButtonParams)
        importRow.addView(makeControl("Vídeo para MP3") { chooseVideoForMp3() }, actionButtonParams)

        searchInput = EditText(this).apply {
            hint = "Pesquisar nas músicas do aparelho"
            setSingleLine(true)
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9292A3.toInt())
            setPadding(14, 8, 14, 8)
            setBackgroundColor(0xFF242432.toInt())
            visibility = android.view.View.GONE
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderTracks() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }

        val libraryHeading = sectionHeading("BIBLIOTECA")
        libraryBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        librarySubBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; visibility = android.view.View.GONE }
        val genreHeadingRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val genreHeading = sectionHeading("GÊNEROS")
        genreHeadingRow.addView(genreHeading, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        genreBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val genreScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(genreBar)
        }

        listHeading = sectionHeading("MINHAS MÚSICAS")
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeList = list
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(list)
        }

        root.addView(brandHeader)
        root.addView(header)
        root.addView(actionRow)
        root.addView(searchInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        root.addView(nowPlaying)
        playbackModeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = android.view.View.VISIBLE
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        listOf("↻¹" to "1×", "∞" to "EVER", "↻" to "ALL", "⤮" to "ALEATÓRIO").forEach { (symbol, mode) ->
            val button = TextView(this).apply {
                text = symbol
                tag = mode
                contentDescription = when (mode) {
                    "1×" -> "Repetir música continuamente"
                    "EVER" -> "Repetir todas as músicas continuamente"
                    "ALL" -> "Tocar a pasta uma vez e parar"
                    else -> "Ativar ou desativar reprodução aleatória"
                }
                gravity = Gravity.CENTER
                textSize = if (mode == "ALEATÓRIO") 24f else 21f
                setPadding(dp(8), 0, dp(8), 0)
                setTextColor(0xFFD8C8E8.toInt())
                setOnClickListener {
                    if (mode == "ALEATÓRIO") {
                        playbackMode = if (playbackMode == "ALEATÓRIO") "ALL" else "ALEATÓRIO"
                        prefs.edit().putString("playback_mode", playbackMode).apply()
                        refreshPlaybackModeButtons()
                        if (playbackMode == "ALEATÓRIO") {
                            if (currentTrack == null) playRandomFromCurrentList()
                            else startService(Intent(this@MainActivity, PlaybackService::class.java)
                                .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, "ALEATÓRIO"))
                        } else {
                            startService(Intent(this@MainActivity, PlaybackService::class.java)
                                .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, "ALL"))
                        }
                    } else {
                        playbackMode = mode
                        prefs.edit().putString("playback_mode", mode).apply()
                        refreshPlaybackModeButtons()
                        startService(Intent(this@MainActivity, PlaybackService::class.java)
                            .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, mode))
                    }
                }
            }
            playbackModeBar.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        playbackMode = prefs.getString("playback_mode", "ALL") ?: "ALL"
        refreshPlaybackModeButtons()
        root.addView(importRow)
        root.addView(libraryHeading)
        root.addView(libraryBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(genreHeadingRow)
        root.addView(genreScroll)
        root.addView(listHeading)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        miniPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(10, 6, 10, 8)
            setBackgroundColor(0xFF21182D.toInt())
            visibility = android.view.View.VISIBLE
        }
        miniPanel.addView(playbackModeBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))
        val miniPlayerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        miniArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFF39264F.toInt())
            setOnClickListener { showFullScreenPlayer() }
        }
        miniPlayerRow.addView(miniArt, LinearLayout.LayoutParams(52, 52))
        val miniText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(10, 0, 6, 0) }
        miniTitle = TextView(this).apply { text = "SAMUSIC"; textSize = 14f; setTextColor(0xFFFFFFFF.toInt()); maxLines = 1 }
        miniArtist = TextView(this).apply { text = "Escolha uma música para começar"; textSize = 12f; setTextColor(0xFFCEB9DF.toInt()); maxLines = 1 }
        miniArt.setImageResource(R.drawable.samusic_launcher)
        miniText.addView(miniTitle)
        miniText.addView(miniArtist)
        miniText.setOnClickListener { showFullScreenPlayer() }
        miniPlayerRow.addView(miniText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        miniPlayerRow.addView(makeControl("⏮") { playRelative(-1) })
        miniPlayerRow.addView(makeControl("⏸") { togglePlayback(); miniArtist.text = "Reprodução pausada" })
        miniPlayerRow.addView(makeControl("⏭") { playRelative(1) })
        miniPanel.addView(miniPlayerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(miniPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(41) })
        setContentView(root)
    }

    private fun refreshPlaybackModeButtons() {
        if (!::playbackModeBar.isInitialized) return
        fun style(button: TextView) {
            val selected = button.tag?.toString() == playbackMode
            button.setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFB99ACF.toInt())
            button.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (selected) 0xFF8A22D6.toInt() else 0x00191321)
                cornerRadius = dp(9).toFloat()
                setStroke(dp(if (selected) 2 else 1), 0xFFB64DFF.toInt())
            }
        }
        for (i in 0 until playbackModeBar.childCount) (playbackModeBar.getChildAt(i) as? TextView)?.let(::style)
        pageModeButtons.forEach(::style)
    }

    private fun dp(value: Int): Int = (resources.displayMetrics.density * value).toInt()

    private fun neonCard() = android.graphics.drawable.GradientDrawable().apply {
        setColor(0xFF191321.toInt())
        cornerRadius = dp(12).toFloat()
        setStroke(dp(1), 0xFFB64DFF.toInt())
    }

    private fun trashAction(description: String, action: () -> Unit) =
        TextView(this).apply {
            contentDescription = description
            text = "🗑"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(0xFFCE55FF.toInt())
            setOnClickListener { action() }
        }

    private fun renderSelectionToolbar() {
        if (!selectionMode) return
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)); background = neonCard() }
        bar.addView(TextView(this).apply { text = "${selectedForTrash.size} selecionada(s)"; setTextColor(0xFFFFFFFF.toInt()); textSize = 13f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(TextView(this).apply { text = "Selecionar todas"; setTextColor(0xFFCE55FF.toInt()); setPadding(dp(5), dp(8), dp(5), dp(8)); setOnClickListener { if (selectedForTrash.size == visibleTracks.size) selectedForTrash.clear() else selectedForTrash.addAll(visibleTracks.map { it.uri.toString() }); renderTracks() } })
        bar.addView(TextView(this).apply {
            text = "☁ Enviar"
            setTextColor(if (selectedForTrash.isEmpty()) 0xFF766080.toInt() else 0xFFCE55FF.toInt())
            setPadding(dp(7), dp(8), dp(7), dp(8))
            setOnClickListener {
                val chosen = visibleTracks.filter { it.uri.toString() in selectedForTrash }
                if (chosen.isNotEmpty()) uploadSelectedTracksToCloud(chosen)
            }
        })
        bar.addView(TextView(this).apply { text = "🗑 Excluir"; setTextColor(0xFFCE55FF.toInt()); setPadding(dp(5), dp(8), dp(5), dp(8)); setOnClickListener { val chosen = visibleTracks.filter { it.uri.toString() in selectedForTrash }; if (chosen.isNotEmpty()) confirmTrashTracks("${chosen.size} música(s) selecionada(s)", chosen.map { it.uri }); selectionMode = false; selectedForTrash.clear(); renderTracks() } })
        bar.addView(TextView(this).apply { text = "✕"; setTextColor(0xFFFFFFFF.toInt()); setPadding(dp(8), dp(8), dp(5), dp(8)); setOnClickListener { selectionMode = false; selectedForTrash.clear(); renderTracks() } })
        list.addView(bar)
    }

    private fun uploadSelectedTracksToCloud(chosen: List<Track>) {
        val token = prefs.getString("auth_access_token", null).orEmpty()
        if (token.isBlank()) {
            Toast.makeText(this, "Conecte sua conta SAMUSIC antes de enviar músicas para a nuvem.", Toast.LENGTH_LONG).show()
            showProfileSettings()
            return
        }
        val progress = android.app.ProgressDialog(this).apply {
            setTitle("Enviando para a nuvem")
            setMessage("Preparando envio...")
            setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL)
            max = chosen.size
            progress = 0
            setCancelable(false)
            show()
        }
        Thread {
            var userId = ""
            var sent = 0
            val failures = mutableListOf<String>()
            try {
                val userConnection = (URL("https://tpnpmfvplkkomzgkzivk.supabase.co/auth/v1/user").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                    setRequestProperty("Authorization", "Bearer $token")
                }
                val userCode = userConnection.responseCode
                val userBody = (if (userCode in 200..299) userConnection.inputStream else userConnection.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                userConnection.disconnect()
                if (userCode !in 200..299) throw Exception("Sua sessão expirou. Entre novamente na conta SAMUSIC.")
                userId = JSONObject(userBody).optString("id")
                if (userId.isBlank()) throw Exception("Não foi possível identificar sua conta.")
            } catch (e: Exception) {
                runOnUiThread {
                    progress.dismiss()
                    Toast.makeText(this, e.message ?: "Falha ao validar a conta.", Toast.LENGTH_LONG).show()
                }
                return@Thread
            }

            chosen.forEachIndexed { index, track ->
                runOnUiThread {
                    progress.setMessage("Enviando ${index + 1} de ${chosen.size}: ${track.title}")
                }
                var objectPath = ""
                try {
                    val displayName = queryDisplayName(track.uri)
                    val safeName = displayName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
                        .ifBlank { "audio_${track.id}.mp3" }
                    objectPath = "$userId/${java.util.UUID.randomUUID()}_$safeName"
                    val mime = contentResolver.getType(track.uri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
                    val length = try { contentResolver.openAssetFileDescriptor(track.uri, "r")?.use { it.length } ?: -1L } catch (_: Exception) { -1L }
                    val uploadUrl = "https://tpnpmfvplkkomzgkzivk.supabase.co/storage/v1/object/samusic-user-library/" +
                        objectPath.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                    val upload = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 20000
                        readTimeout = 120000
                        doOutput = true
                        setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                        setRequestProperty("Authorization", "Bearer $token")
                        setRequestProperty("Content-Type", mime)
                        setRequestProperty("x-upsert", "false")
                        if (length > 0L) setFixedLengthStreamingMode(length) else setChunkedStreamingMode(64 * 1024)
                    }
                    val input = contentResolver.openInputStream(track.uri) ?: throw Exception("Não foi possível ler o arquivo.")
                    input.use { source -> upload.outputStream.use { destination -> source.copyTo(destination) } }
                    val uploadCode = upload.responseCode
                    val uploadBody = (if (uploadCode in 200..299) upload.inputStream else upload.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    upload.disconnect()
                    if (uploadCode !in 200..299) throw Exception("Upload recusado (HTTP $uploadCode): ${uploadBody.take(180)}")

                    val row = JSONObject().apply {
                        put("user_id", userId)
                        put("title", track.title)
                        put("artist", track.artist)
                        put("album", track.album)
                        put("genre", effectiveGenres(track).joinToString(", "))
                        put("object_path", objectPath)
                        put("mime_type", mime)
                        put("file_size", if (length > 0L) length else JSONObject.NULL)
                    }
                    val insert = (URL("https://tpnpmfvplkkomzgkzivk.supabase.co/rest/v1/samusic_user_library").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 20000
                        doOutput = true
                        setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                        setRequestProperty("Authorization", "Bearer $token")
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Prefer", "return=minimal")
                    }
                    insert.outputStream.use { it.write(row.toString().toByteArray(Charsets.UTF_8)) }
                    val insertCode = insert.responseCode
                    val insertBody = (if (insertCode in 200..299) insert.inputStream else insert.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    insert.disconnect()
                    if (insertCode !in 200..299) {
                        try {
                            val deleteUrl = "https://tpnpmfvplkkomzgkzivk.supabase.co/storage/v1/object/samusic-user-library/" +
                                objectPath.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                            (URL(deleteUrl).openConnection() as HttpURLConnection).apply {
                                requestMethod = "DELETE"
                                setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                                setRequestProperty("Authorization", "Bearer $token")
                                responseCode
                                disconnect()
                            }
                        } catch (_: Exception) {}
                        throw Exception("Arquivo enviado, mas não foi possível salvar os dados (HTTP $insertCode).")
                    }
                    sent++
                } catch (e: Exception) {
                    failures.add("${track.title}: ${e.message ?: "falha no envio"}")
                }
                runOnUiThread { progress.progress = index + 1 }
            }
            runOnUiThread {
                progress.dismiss()
                selectionMode = false
                selectedForTrash.clear()
                renderTracks()
                val message = if (failures.isEmpty()) {
                    "$sent música(s) enviada(s) com sucesso. As cópias do celular foram mantidas."
                } else {
                    "$sent de ${chosen.size} enviada(s). Falhas: ${failures.size}. As cópias locais foram mantidas."
                }
                AlertDialog.Builder(this).setTitle("Envio para a nuvem")
                    .setMessage(message + if (failures.isNotEmpty()) "\\n\\n" + failures.take(4).joinToString("\\n") else "")
                    .setPositiveButton("OK", null).create().also { dialog ->
                        dialog.show()
                        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
                    }
            }
        }.start()
    }

    private fun toggleTrackSelection(track: Track) {
        selectionMode = true
        val key = track.uri.toString()
        if (!selectedForTrash.add(key)) selectedForTrash.remove(key)
        renderTracks()
    }
    private fun showTrashBin() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            settingsDialog("Lixeira", "A lixeira do Android exige Android 11 ou superior.")
            return
        }
        data class DeletedAudio(val uri: Uri, val title: String, val expiresAtSeconds: Long?)
        val media = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val deleted = mutableListOf<DeletedAudio>()
        try {
            val cols = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.MediaColumns.DATE_EXPIRES
            )
            val queryArgs = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Audio.Media.IS_TRASHED}=1")
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_EXPIRES} ASC")
            }
            contentResolver.query(media, cols, queryArgs, null)?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val expires = c.getColumnIndex(MediaStore.MediaColumns.DATE_EXPIRES)
                while (c.moveToNext()) {
                    val expiresAt = if (expires >= 0 && !c.isNull(expires)) c.getLong(expires).takeIf { it > 0L } else null
                    deleted.add(
                        DeletedAudio(
                            ContentUris.withAppendedId(media, c.getLong(id)),
                            c.getString(title).orEmpty(),
                            expiresAt
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao abrir lixeira: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        content.addView(TextView(this).apply {
            text = if (deleted.isEmpty()) "A lixeira está vazia." else "Os áudios permanecem na lixeira por até 30 dias. Você pode restaurar ou excluir definitivamente antes disso."
            textSize = 12f
            setTextColor(0xFFBFA9D2.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(12))
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("Lixeira • ${deleted.size} áudio(s)")
            .setView(ScrollView(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(content) })
            .setNegativeButton("Sair da lixeira", null)
            .create()

        deleted.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = neonCard()
            }
            card.addView(TextView(this).apply {
                text = item.title.ifBlank { "Áudio sem título" }
                textSize = 14f
                setTextColor(0xFFF4E9FF.toInt())
                maxLines = 2
            })
            val remainingText = when {
                item.expiresAtSeconds == null -> "Prazo de exclusão controlado pelo Android"
                else -> {
                    val millisLeft = item.expiresAtSeconds * 1000L - System.currentTimeMillis()
                    val daysLeft = kotlin.math.ceil(millisLeft.coerceAtLeast(0L) / 86_400_000.0).toInt()
                    if (daysLeft <= 0) "Prazo encerrado • aguardando limpeza do Android"
                    else "Exclusão definitiva em ${daysLeft} dia(s)"
                }
            }
            card.addView(TextView(this).apply {
                text = remainingText
                textSize = 12f
                setTextColor(0xFFCE8BFF.toInt())
                setPadding(0, dp(5), 0, dp(8))
            })
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            actions.addView(TextView(this).apply {
                text = "Restaurar"
                textSize = 13f
                setTextColor(0xFF72D99A.toInt())
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    try {
                        val request = MediaStore.createTrashRequest(contentResolver, listOf(item.uri), false)
                        pendingTrashBinRefresh = true
                        startIntentSenderForResult(request.intentSender, requestCodeTrash, null, 0, 0, 0)
                    } catch (e: Exception) {
                        Toast.makeText(this@MainActivity, "Não foi possível restaurar: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            })
            actions.addView(TextView(this).apply {
                text = "Excluir definitivamente"
                textSize = 12f
                setTextColor(0xFFFF7777.toInt())
                setPadding(dp(8), dp(8), dp(2), dp(8))
                setOnClickListener {
                    try {
                        val request = MediaStore.createDeleteRequest(contentResolver, listOf(item.uri))
                        pendingTrashBinRefresh = true
                        startIntentSenderForResult(request.intentSender, requestCodeTrash, null, 0, 0, 0)
                    } catch (e: Exception) {
                        Toast.makeText(this@MainActivity, "Não foi possível excluir definitivamente: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            })
            card.addView(actions)
            content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }
        trashDialog = dialog
        dialog.setOnDismissListener { if (trashDialog === dialog) trashDialog = null }
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
    }
    private fun confirmTrashTracks(itemName: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val card = TextView(this).apply {
            text = itemName
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(0xFFF4E9FF.toInt())
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = neonCard()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setBackgroundColor(0xFF000000.toInt())
            addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(TextView(this@MainActivity).apply {
                text = "Tem certeza que deseja excluir $itemName?"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(0, dp(16), 0, dp(8))
            })
            addView(TextView(this@MainActivity).apply {
                text = "O item ficará na lixeira por 30 dias. A cópia da nuvem não será apagada."
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(0xFFBFA9D2.toInt())
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Lixeira")
            .setView(content)
            .setPositiveButton("Confirmar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        val request = MediaStore.createTrashRequest(contentResolver, uris.distinct(), true)
                        pendingTrashUris = uris.distinct().map { it.toString() }
                        startIntentSenderForResult(request.intentSender, requestCodeTrash, null, 0, 0, 0)
                        dialog.dismiss()
                    } catch (error: Exception) {
                        Toast.makeText(this, "Não foi possível enviar para a lixeira: ${error.message}", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "A lixeira com prazo de 30 dias exige Android 11 ou superior.", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    private fun editTrackMetadata(track: Track) {
        val current = trackMetadata(track)
        val fields = listOf(
            "singer" to "Cantor / intérprete",
            "band" to "Banda",
            "genre" to "Gênero",
            "composer" to "Compositor",
            "year" to "Ano de criação / lançamento"
        )
        val inputs = fields.map { (key, label) ->
            key to neonInput(label).apply {
                setText(current.optString(key, when (key) {
                    "singer" -> track.artist
                    "genre" -> track.genres.joinToString(", ")
                    else -> ""
                }))
            }
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            inputs.forEach { (_, input) ->
                addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle("Editar dados da música")
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar", null).create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val map = metadataMap()
                val values = JSONObject()
                inputs.forEach { (key, input) -> values.put(key, input.text.toString().trim()) }
                map.put(track.uri.toString(), values)
                val genres = genreMap()
                val genre = values.optString("genre", "").trim()
                if (genre.isBlank()) genres.remove(track.uri.toString()) else genres.put(track.uri.toString(), genre)
                prefs.edit().putString("track_metadata", map.toString())
                    .putString("genre_assignments", genres.toString()).apply()
                dialog.dismiss()
                loadTracks()
                Toast.makeText(this, "Dados da música atualizados.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun renewTrack(track: Track) {
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, track.uri)
            val values = trackMetadata(track)
            fun read(key: Int): String = retriever.extractMetadata(key)
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }.orEmpty()
            listOf(
                "singer" to MediaMetadataRetriever.METADATA_KEY_ARTIST,
                "band" to MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                "genre" to MediaMetadataRetriever.METADATA_KEY_GENRE,
                "composer" to MediaMetadataRetriever.METADATA_KEY_COMPOSER,
                "year" to MediaMetadataRetriever.METADATA_KEY_YEAR
            ).forEach { (name, key) -> read(key).takeIf { it.isNotBlank() }?.let { values.put(name, it) } }
            retriever.release()
            val map = metadataMap()
            map.put(track.uri.toString(), values)
            val genres = genreMap()
            values.optString("genre").takeIf { it.isNotBlank() }?.let { genres.put(track.uri.toString(), it) }
            prefs.edit().putString("track_metadata", map.toString())
                .putString("genre_assignments", genres.toString()).apply()
            loadTracks()
            Toast.makeText(this, "Informações do arquivo atualizadas. Você pode editá-las nos três pontinhos.", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            Toast.makeText(this, "Não foi possível renovar os dados: ${error.message ?: "arquivo indisponível"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTrackInfo(track: Track) {
        val retriever = MediaMetadataRetriever()
        val fields = try {
            retriever.setDataSource(this, track.uri)
            fun meta(key: Int): String = retriever.extractMetadata(key)?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) } ?: "Não informado"
            listOf("Música" to track.title, "Artista / banda" to track.artist, "Álbum" to track.album,
                "Ano de lançamento" to meta(MediaMetadataRetriever.METADATA_KEY_YEAR),
                "Compositor" to meta(MediaMetadataRetriever.METADATA_KEY_COMPOSER),
                "Gênero" to track.genres.joinToString(", ").ifBlank { "Não informado" },
                "Origem" to track.folder)
        } catch (_: Exception) {
            listOf("Música" to track.title, "Artista / banda" to track.artist, "Álbum" to track.album,
                "Ano de lançamento" to "Não informado", "Compositor" to "Não informado",
                "Gênero" to track.genres.joinToString(", ").ifBlank { "Não informado" }, "Origem" to track.folder)
        } finally { try { retriever.release() } catch (_: Exception) {} }
        val meta = trackMetadata(track)
        val displayFields = listOf(
            "Música" to track.title,
            "Cantor / intérprete" to metadataValue(track, "singer", track.artist),
            "Banda" to metadataValue(track, "band", "Não informado"),
            "Álbum" to track.album,
            "Ano de criação / lançamento" to metadataValue(track, "year", fields.firstOrNull { it.first == "Ano de lançamento" }?.second ?: "Não informado"),
            "Compositor" to metadataValue(track, "composer", fields.firstOrNull { it.first == "Compositor" }?.second ?: "Não informado"),
            "Gênero" to metadataValue(track, "genre", track.genres.joinToString(", ").ifBlank { "Não informado" }),
            "Origem" to track.folder
        )
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)) }
        displayFields.forEach { (key, value) ->
            body.addView(TextView(this).apply {
                text = key + "\\n" + value
                textSize = 14f
                setTextColor(0xFFF4E9FF.toInt())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = neonCard()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(7) })
        }
        AlertDialog.Builder(this).setTitle("Informações da música")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            }
    }

    private fun topIcon(iconRes: Int, description: String, action: () -> Unit) =
        android.widget.ImageButton(this).apply {
            contentDescription = description
            setImageResource(iconRes)
            imageTintList = android.content.res.ColorStateList.valueOf(0xFFF1E4FF.toInt())
            scaleType = android.widget.ImageView.ScaleType.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0xFF30213F.toInt())
                setStroke(dp(1), 0xFF68458A.toInt())
            }
            setPadding(dp(9), dp(9), dp(9), dp(9))
            val size = dp(36)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnClickListener { action() }
        }

    private fun showSettings() {
        val sections = listOf(
            "SAMUSIC ID" to { runSamusicId() },
            "Perfil" to { showProfileSettings() },
            "Reprodução" to { showPlaybackSettings() },
            "Áudio e equalizador" to { showAudioSettings() },
            "Biblioteca e organização" to { showLibrarySettings() },
            "Nuvem e downloads" to { showCloudSettings() },
            "Notificações" to { showNotificationSettings() },
            "Aparência" to { showAppearanceSettings() },
            "Armazenamento" to { showStorageSettings() },
            "Privacidade" to { showPrivacySettings() },
            "Sobre o SAMUSIC" to { showAboutSettings() }
        )
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        sections.forEach { (label, action) ->
            content.addView(TextView(this).apply {
                text = label
                textSize = 15f
                setTextColor(0xFFCE55FF.toInt())
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = neonCard()
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        AlertDialog.Builder(this).setTitle("Configurações").setView(ScrollView(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(content) })
            .setNegativeButton("Fechar", null).create().also { dialog -> dialog.show(); dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt())); dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt()) }
    }

    private fun settingsDialog(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton("Entendi", null).create().also { dialog -> dialog.show(); dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt())); dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt()) }
    }

    private fun loadProfilePhoto() {
        if (!::profileAvatar.isInitialized) return
        val savedPhoto = prefs.getString("profile_photo", null)
        if (savedPhoto.isNullOrBlank()) {
            profileAvatar.setImageResource(android.R.drawable.ic_menu_myplaces)
            return
        }
        if (savedPhoto.startsWith("https://") || savedPhoto.startsWith("http://")) {
            Thread {
                try {
                    val bitmap = URL(savedPhoto).openStream().use { BitmapFactory.decodeStream(it) }
                    runOnUiThread {
                        if (bitmap != null && ::profileAvatar.isInitialized) profileAvatar.setImageBitmap(bitmap)
                    }
                } catch (_: Exception) { }
            }.start()
            return
        }
        try {
            profileAvatar.setImageURI(Uri.parse(savedPhoto))
            if (profileAvatar.drawable == null) profileAvatar.setImageResource(android.R.drawable.ic_menu_myplaces)
        } catch (_: Exception) {
            profileAvatar.setImageResource(android.R.drawable.ic_menu_myplaces)
        }
    }

    private fun showProfileSettings() {
        val name = neonInput("Nome").apply { setSingleLine(true); setText(prefs.getString("profile_name", "Perfil")) }
        val email = neonInput("E-mail").apply { setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val password = neonInput("Senha").apply { setSingleLine(true); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val photoButton = neonAction(if (prefs.getString("profile_photo", null).isNullOrBlank()) "＋ Foto do perfil" else "Trocar foto do perfil") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(picker, requestCodeProfilePhoto)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            setBackgroundColor(0xFF09070D.toInt())
        }
        content.addView(TextView(this).apply {
            text = "CONECTAR COM:"; textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFCE8BFF.toInt()); setPadding(0, 0, 0, dp(8))
        })
        val socialRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(Triple("G", "Google", "google"), Triple("●", "Apple", "apple"), Triple("f", "Facebook", "facebook")).forEach { (mark, label, provider) ->
            val button = Button(this).apply {
                text = "$mark  $label"; isAllCaps = false; textSize = 12f
                setTextColor(0xFFF8EFFF.toInt()); background = neonCard()
                setOnClickListener { connectSocialAccount(provider) }
            }
            socialRow.addView(button, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginEnd = dp(4); marginStart = dp(4)
            })
        }
        content.addView(socialRow)
        content.addView(TextView(this).apply {
            text = "Ou criar conta"; textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFCE8BFF.toInt()); setPadding(0, dp(18), 0, dp(8))
        })
        content.addView(name, providerButtonParams())
        content.addView(email, providerButtonParams())
        content.addView(password, providerButtonParams())
        content.addView(photoButton, providerButtonParams())
        var profileDialog: AlertDialog? = null
        content.addView(neonAction("Já tenho conta? Entrar") {
            val mail = email.text.toString().trim()
            val pass = password.text.toString()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) email.error = "Informe um e-mail válido"
            else if (pass.isBlank()) password.error = "Informe sua senha"
            else {
                profileDialog?.dismiss()
                signInSamusicAccount(mail, pass)
            }
        }, providerButtonParams())
        content.addView(TextView(this).apply {
            text = if (prefs.getString("auth_access_token", null).isNullOrBlank()) "Você pode usar o SAMUSIC sem criar conta." else "Conta conectada ao SAMUSIC."
            textSize = 11f; setTextColor(0xFFBFA8CC.toInt()); setPadding(0, dp(8), 0, dp(4))
        })
        val scroll = ScrollView(this).apply { isFillViewport = false; addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle("PERFIL")
            .setView(scroll).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null).create()
        profileDialog = dialog
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(0xFFCE55FF.toInt())
                setOnClickListener {
                    val profileName = name.text.toString().trim().ifBlank { "Perfil" }
                    val mail = email.text.toString().trim()
                    val pass = password.text.toString()
                    prefs.edit().putString("profile_name", profileName).apply()
                    greeting.text = profileName
                    if (mail.isBlank() && pass.isBlank()) {
                        Toast.makeText(this@MainActivity, "Perfil salvo.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    } else if (mail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) {
                        email.error = "Informe um e-mail válido"
                    } else if (pass.length < 6) {
                        password.error = "A senha precisa ter pelo menos 6 caracteres"
                    } else {
                        dialog.dismiss()
                        createSamusicAccount(profileName, mail, pass)
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFD9B8F0.toInt())
        }
        dialog.show()
    }

    private fun connectSocialAccount(provider: String) {
        val redirect = "samusic://auth/callback"
        val url = "https://tpnpmfvplkkomzgkzivk.supabase.co/auth/v1/authorize?provider=" +
            URLEncoder.encode(provider, "UTF-8") + "&redirect_to=" + URLEncoder.encode(redirect, "UTF-8")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir o login de $provider.", Toast.LENGTH_LONG).show()
        }
    }

    private fun createSamusicAccount(profileName: String, email: String, password: String) {
        Thread {
            var message = "Não foi possível criar a conta."
            var success = false
            try {
                val endpoint = URL("https://tpnpmfvplkkomzgkzivk.supabase.co/auth/v1/signup?redirect_to=" + URLEncoder.encode("samusic://auth/callback", "UTF-8"))
                val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 15000
                    doOutput = true
                    setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                }
                val body = JSONObject().apply {
                    put("email", email); put("password", password)
                    put("data", JSONObject().put("full_name", profileName))
                }.toString()
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                val json = JSONObject(response.ifBlank { "{}" })
                if (code in 200..299) {
                    success = true
                    val token = json.optString("access_token")
                    val editor = prefs.edit().putString("profile_name", profileName).putString("profile_email", email)
                    if (token.isNotBlank()) editor.putString("auth_access_token", token)
                    editor.apply()
                    message = if (token.isBlank()) "Conta criada. Confira seu e-mail para confirmar o cadastro." else "Conta criada e conectada ao SAMUSIC!"
                } else {
                    message = json.optString("msg", json.optString("message", json.optString("error_description", "Verifique os dados e tente novamente.")))
                }
            } catch (e: Exception) {
                message = "Falha de conexão. Verifique a internet e tente novamente."
            }
            val result = message
            val created = success
            runOnUiThread {
                if (created) greeting.text = profileName
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun signInSamusicAccount(email: String, password: String) {
        Thread {
            var token = ""
            var message = "Não foi possível entrar. Confira e-mail e senha."
            try {
                val endpoint = URL("https://tpnpmfvplkkomzgkzivk.supabase.co/auth/v1/token?grant_type=password")
                val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 15000
                    doOutput = true
                    setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                }
                val body = JSONObject().put("email", email).put("password", password).toString()
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                val json = JSONObject(response.ifBlank { "{}" })
                if (code in 200..299) {
                    token = json.optString("access_token")
                    val refresh = json.optString("refresh_token")
                    prefs.edit().putString("auth_access_token", token).putString("auth_refresh_token", refresh)
                        .putString("profile_email", email).apply()
                    message = "Login realizado."
                } else {
                    message = json.optString("msg", json.optString("message", message))
                }
            } catch (_: Exception) {
                message = "Falha de conexão. Verifique a internet e tente novamente."
            }
            val result = message
            val access = token
            runOnUiThread {
                Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                if (access.isNotBlank()) loadSocialProfile(access)
            }
        }.start()
    }

    private fun handleAuthCallback(callbackIntent: Intent?) {
        val callback = callbackIntent?.data ?: return
        if (callback.scheme != "samusic" || callback.host != "auth") return
        val values = mutableMapOf<String, String>()
        listOf(callback.query, callback.fragment).filterNotNull().forEach { part ->
            part.split("&").forEach { item ->
                val pair = item.split("=", limit = 2)
                if (pair.size == 2) values[android.net.Uri.decode(pair[0])] = android.net.Uri.decode(pair[1])
            }
        }
        val token = values["access_token"].orEmpty()
        val error = values["error_description"] ?: values["error"]
        if (token.isBlank()) {
            Toast.makeText(this, error ?: "O login social não foi concluído. Confira se o provedor está habilitado.", Toast.LENGTH_LONG).show()
            return
        }
        prefs.edit().putString("auth_access_token", token)
            .putString("auth_refresh_token", values["refresh_token"].orEmpty()).apply()
        loadSocialProfile(token)
    }

    private fun loadSocialProfile(token: String) {
        Thread {
            try {
                val connection = (URL("https://tpnpmfvplkkomzgkzivk.supabase.co/auth/v1/user").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 12000; readTimeout = 12000
                    setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                    setRequestProperty("Authorization", "Bearer $token")
                }
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val user = JSONObject(response)
                val metadata = user.optJSONObject("user_metadata") ?: JSONObject()
                val displayName = metadata.optString("full_name", metadata.optString("name", user.optString("email", "Perfil")))
                val avatar = metadata.optString("avatar_url", metadata.optString("picture", ""))
                prefs.edit().putString("profile_name", displayName).putString("profile_email", user.optString("email")).apply()
                if (avatar.isNotBlank()) prefs.edit().putString("profile_photo", avatar).apply()
                runOnUiThread {
                    if (::greeting.isInitialized) greeting.text = displayName
                    loadProfilePhoto()
                    Toast.makeText(this, "Conta conectada: $displayName", Toast.LENGTH_LONG).show()
                }
            } catch (_: Exception) {
                runOnUiThread { Toast.makeText(this, "Conta conectada, mas não foi possível carregar os dados do perfil.", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthCallback(intent)
    }

    private fun showPlaybackSettings() {
        val keys = arrayOf("auto_next", "remember_last_track", "keep_screen_on_player")
        val labels = arrayOf("Avançar automaticamente ao terminar a música", "Guardar a última música reproduzida", "Manter a tela ligada no player")
        val checked = BooleanArray(keys.size) { prefs.getBoolean(keys[it], it != 1) }
        AlertDialog.Builder(this).setTitle("Reprodução")
            .setMultiChoiceItems(labels, checked) { _, which, value ->
                prefs.edit().putBoolean(keys[which], value).apply()
            }
            .setPositiveButton("Concluir", null).show()
    }

    private fun showAudioSettings() {
        val options = arrayOf("Equalizador do aparelho", "Normalização de volume", "Qualidade de áudio")
        AlertDialog.Builder(this).setTitle("Áudio")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> settingsDialog("Equalizador", "O controle de equalizador próprio ainda não está integrado nesta versão.")
                    1 -> settingsDialog("Normalização de volume", "A normalização automática ainda não está disponível nesta versão.")
                    2 -> settingsDialog("Qualidade de áudio", "Arquivos locais são reproduzidos na qualidade original. A qualidade dos downloads depende do arquivo disponível na nuvem.")
                }
            }.show()
    }

    private fun showLibrarySettings() {
        val options = arrayOf("Atualizar biblioteca agora", "Limpar histórico de reprodução", "Executar SAMUSIC ID")
        AlertDialog.Builder(this).setTitle("Biblioteca")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> loadTracks()
                    1 -> AlertDialog.Builder(this).setTitle("Limpar histórico?")
                        .setMessage("Remove apenas a lista de reproduções recentes. Seus arquivos não serão apagados.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Limpar") { _, _ ->
                            prefs.edit().putString("history", "[]").apply()
                            if (libraryMode == "Histórico") renderTracks()
                            Toast.makeText(this, "Histórico limpo.", Toast.LENGTH_SHORT).show()
                        }.show()
                    2 -> runSamusicId()
                }
            }.show()
    }

    private fun showCloudSettings() {
        val options = arrayOf("Abrir catálogo na nuvem", "Importar arquivos do aparelho")
        AlertDialog.Builder(this).setTitle("Nuvem e downloads")
            .setItems(options) { _, which ->
                if (which == 0) startActivity(Intent(this, CloudActivity::class.java))
                else chooseAudioFiles()
            }.show()
    }

    private fun showNotificationSettings() {
        val enabled = prefs.getBoolean("app_notifications", true)
        AlertDialog.Builder(this).setTitle("Notificações")
            .setMessage("Avisos de novidades e atualizações: " + if (enabled) "ativados." else "desativados.")
            .setPositiveButton(if (enabled) "Desativar avisos" else "Ativar avisos") { _, _ ->
                prefs.edit().putBoolean("app_notifications", !enabled).apply()
                showNotificationSettings()
            }.setNegativeButton("Voltar", null).show()
    }

    private fun showAppearanceSettings() {
        val options = arrayOf("Tema escuro (padrão)", "Identidade roxa SAMUSIC")
        AlertDialog.Builder(this).setTitle("Aparência")
            .setItems(options) { _, which ->
                prefs.edit().putString("appearance", if (which == 0) "dark" else "purple").apply()
                settingsDialog("Aparência", "Preferência salva. A personalização completa do tema ainda será aplicada em uma atualização visual.")
            }.show()
    }

    private fun showStorageSettings() {
        val options = arrayOf("Ver espaço do aplicativo", "Limpar cache temporário")
        AlertDialog.Builder(this).setTitle("Armazenamento")
            .setItems(options) { _, which ->
                if (which == 0) {
                    val bytes = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                    settingsDialog("Armazenamento", "Cache temporário: " + "%.1f MB".format(bytes / 1048576.0) + ". Suas músicas pessoais não fazem parte desse cache.")
                } else {
                    AlertDialog.Builder(this).setTitle("Limpar cache?")
                        .setMessage("Remove somente arquivos temporários do SAMUSIC. Não apaga músicas, playlists ou arquivos do aparelho.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Limpar") { _, _ ->
                            cacheDir.deleteRecursively()
                            cacheDir.mkdirs()
                            Toast.makeText(this, "Cache temporário limpo.", Toast.LENGTH_SHORT).show()
                        }.show()
                }
            }.show()
    }

    private fun showPrivacySettings() {
        settingsDialog("Privacidade", "A biblioteca local é lida no aparelho. O SAMUSIC ID analisa metadados localmente. O catálogo em nuvem mostra apenas faixas aprovadas. Não compartilhe arquivos protegidos por direitos autorais sem autorização.")
    }

    private fun showAboutSettings() {
        settingsDialog("SAMUSIC • SIER CORP", "Seu universo de música.\nVersão 1.0.0\n\nOrganize, reproduza e descubra suas músicas.")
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

    private fun chooseVideoForMp3() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "video/*" }
        startActivityForResult(intent, requestCodeVideoToMp3)
    }

    private fun showVideoMp3Details(videoUri: Uri) {
        pendingVideoUri = videoUri
        val name = neonInput("Nome do arquivo MP3").apply { setText(prefs.getString("video_mp3_name", queryDisplayName(videoUri).substringBeforeLast('.')) ?: "") }
        val singer = neonInput("Cantor / intérprete").apply { setText(prefs.getString("video_mp3_singer", "") ?: "") }
        val band = neonInput("Banda").apply { setText(prefs.getString("video_mp3_band", "") ?: "") }
        val genre = neonInput("Gênero").apply { setText(prefs.getString("video_mp3_genre", "") ?: "") }
        val composer = neonInput("Compositor").apply { setText(prefs.getString("video_mp3_composer", "") ?: "") }
        val year = neonInput("Ano de criação / lançamento").apply { setText(prefs.getString("video_mp3_year", "") ?: "") }
        val folderLabel = TextView(this).apply {
            text = "Pasta: " + (prefs.getString("video_mp3_folder_name", "Música/SAMUSIC") ?: "Música/SAMUSIC")
            textSize = 13f; setTextColor(0xFFCE8BFF.toInt()); setPadding(dp(12), dp(10), dp(12), dp(10)); background = neonCard()
        }
        val chooseFolder = neonAction("Escolher pasta de destino") {
            listOf("name" to name.text.toString(), "singer" to singer.text.toString(), "band" to band.text.toString(),
                "genre" to genre.text.toString(), "composer" to composer.text.toString(), "year" to year.text.toString())
                .forEach { prefs.edit().putString("video_mp3_" + it.first, it.second).apply() }
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), requestCodeVideoFolder)
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(0xFF000000.toInt())
            listOf<android.view.View>(name, singer, band, genre, composer, year, folderLabel, chooseFolder).forEach {
                addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle("Converter vídeo para MP3")
            .setView(ScrollView(this).apply { setBackgroundColor(0xFF000000.toInt()); addView(form) })
            .setNegativeButton("Cancelar", null).setPositiveButton("Converter", null).create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val fileName = name.text.toString().trim()
                if (fileName.isBlank()) { name.error = "Informe o nome do MP3"; return@setOnClickListener }
                val metadata = JSONObject().apply {
                    put("singer", singer.text.toString().trim()); put("band", band.text.toString().trim())
                    put("genre", genre.text.toString().trim()); put("composer", composer.text.toString().trim())
                    put("year", year.text.toString().trim())
                }
                dialog.dismiss(); convertVideoToMp3(videoUri, fileName, metadata)
            }
        }
        dialog.show()
    }

    private fun convertVideoToMp3(videoUri: Uri, title: String, metadata: JSONObject) {
        Toast.makeText(this, "Convertendo vídeo para MP3…", Toast.LENGTH_LONG).show()
        CoroutineScope(Dispatchers.IO).launch {
            val stamp = System.currentTimeMillis()
            val input = File(cacheDir, "samusic_video_input_" + stamp)
            val output = File(cacheDir, "samusic_audio_" + stamp + ".mp3")
            try {
                contentResolver.openInputStream(videoUri).use { source ->
                    if (source == null) throw IllegalStateException("Não foi possível abrir o vídeo.")
                    input.outputStream().use { target -> source.copyTo(target) }
                }
                val ffmpeg = FFmpeg.initialize(this@MainActivity)
                val success = ffmpeg.execute(listOf("-y", "-i", input.absolutePath, "-map", "0:a:0", "-vn",
                    "-codec:a", "libmp3lame", "-b:a", "192k", "-id3v2_version", "3", output.absolutePath))
                if (!success || !output.exists() || output.length() == 0L) throw IllegalStateException("O vídeo não contém uma faixa de áudio compatível.")
                val savedUri = saveConvertedMp3(output, title)
                withContext(Dispatchers.Main) {
                    val map = metadataMap(); map.put(savedUri.toString(), metadata)
                    val genres = genreMap(); metadata.optString("genre").takeIf { it.isNotBlank() }?.let { genres.put(savedUri.toString(), it) }
                    prefs.edit().putString("track_metadata", map.toString()).putString("genre_assignments", genres.toString()).apply()
                    val artist = metadata.optString("singer").ifBlank { "Artista desconhecido" }
                    val folder = prefs.getString("video_mp3_folder_name", "SAMUSIC • Convertidos") ?: "SAMUSIC • Convertidos"
                    tracks.add(Track(importedId--, title, artist, metadata.optString("genre").takeIf { it.isNotBlank() }?.let { setOf(it) } ?: emptySet(),
                        folder, savedUri, "Áudio extraído", true))
                    selectedFolder = folder; renderFolderFilters(); renderGenreFilters(); renderTracks()
                    nowPlaying.text = "MP3 criado: " + title
                    Toast.makeText(this@MainActivity, "MP3 salvo na pasta escolhida.", Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { Toast.makeText(this@MainActivity, "Falha na conversão: " + (error.message ?: "erro desconhecido"), Toast.LENGTH_LONG).show() }
            } finally { input.delete(); output.delete() }
        }
    }

    private fun saveConvertedMp3(source: File, title: String): Uri {
        val safeTitle = title.replace(Regex("[\\\\/:*?<>|]"), "_").removeSuffix(".mp3").ifBlank { "SAMUSIC_audio" }
        val fileName = safeTitle + ".mp3"
        val treeText = prefs.getString("video_mp3_folder_uri", null)
        if (!treeText.isNullOrBlank()) {
            val tree = Uri.parse(treeText)
            val root = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
            val created = android.provider.DocumentsContract.createDocument(contentResolver, root, "audio/mpeg", fileName)
                ?: throw IllegalStateException("Não foi possível criar o MP3 na pasta escolhida.")
            try {
                contentResolver.openOutputStream(created, "w").use { target ->
                    if (target == null) throw IllegalStateException("Não foi possível salvar o MP3.")
                    source.inputStream().use { it.copyTo(target) }
                }
            } catch (error: Exception) { contentResolver.delete(created, null, null); throw error }
            return created
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName); put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/SAMUSIC"); put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Não foi possível criar o MP3 na biblioteca.")
            try {
                contentResolver.openOutputStream(uri, "w").use { target ->
                    if (target == null) throw IllegalStateException("Não foi possível salvar o MP3.")
                    source.inputStream().use { it.copyTo(target) }
                }
            } catch (error: Exception) { contentResolver.delete(uri, null, null); throw error }
            return uri
        }
        val directory = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "SAMUSIC").apply { mkdirs() }
        val destination = File(directory, fileName); source.copyTo(destination, overwrite = true); return Uri.fromFile(destination)
    }

    private fun makeControl(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF673AB7.toInt(), 0xFF9C4DCC.toInt(), 0xFFCE8BFF.toInt())
            ).apply { cornerRadius = 28f }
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

    private fun showCloudCatalogInfo() {
        startActivity(Intent(this, CloudActivity::class.java))
    }

    private fun neonInput(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setSingleLine(true)
        textSize = 15f
        setTextColor(0xFFFFFFFF.toInt())
        setHintTextColor(0xFFAA91BC.toInt())
        setPadding(dp(12), dp(11), dp(12), dp(11))
        background = neonCard()
    }

    private fun neonAction(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(0xFFF8EFFF.toInt())
        setPadding(dp(12), dp(13), dp(12), dp(13))
        background = neonCard()
        setOnClickListener { action() }
    }

    private fun showImportOptions() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0xFF101018.toInt())
        }
        fun section(title: String, subtitle: String) {
            content.addView(TextView(this).apply {
                text = title
                textSize = 12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                setTextColor(0xFFCE8BFF.toInt())
                setPadding(dp(2), dp(12), dp(2), dp(2))
            })
            content.addView(TextView(this).apply {
                text = subtitle
                textSize = 11f
                setTextColor(0xFFBFA8CC.toInt())
                setPadding(dp(2), 0, dp(2), dp(8))
            })
        }
        section("📱  DO SEU CELULAR", "Escolha arquivos de áudio salvos no aparelho.")
        content.addView(neonAction("＋  Selecionar arquivos de música") { chooseAudioFiles() }, providerButtonParams())
        section("📦  4SHARED", "Abra o 4shared para localizar e baixar músicas disponíveis na sua conta.")
        content.addView(neonAction("Abrir 4shared") { openFourShared() }, providerButtonParams())
        section("🌐  PESQUISAR NA INTERNET", "Encontre a música; o download depende da autorização oferecida pela fonte.")
        content.addView(neonAction("⌕  Pesquisar músicas e artistas") { showMusicProvidersSearch() }, providerButtonParams())
        section("☁  SUA NUVEM", "Acesse sua biblioteca pessoal do SAMUSIC.")
        content.addView(neonAction("↓  Baixar músicas da nuvem") { startActivity(Intent(this, CloudActivity::class.java)) }, providerButtonParams())
        content.addView(neonAction("↑  Enviar músicas para a nuvem") {
            AlertDialog.Builder(this).setTitle("Enviar para a nuvem")
                .setMessage("O envio será liberado quando a área de nuvem e as permissões de armazenamento/compartilhamento estiverem conectadas.")
                .setPositiveButton("Entendi", null).show().apply { window?.setBackgroundDrawable(neonCard()) }
        }, providerButtonParams())
        section("🕘  ATIVIDADE", "Consulte arquivos que você já tentou baixar.")
        content.addView(neonAction("Histórico de downloads") { showDownloadHistory() }, providerButtonParams())
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        AlertDialog.Builder(this).setTitle("IMPORTAR MÚSICA").setView(scroll)
            .setNegativeButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF101018.toInt()))
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun openFourShared() {
        val packageName = "com.forshared.files"
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            val storeIntent = Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=com.forshared.files"))
            startActivity(storeIntent)
        }
    }

    private fun showMusicProvidersSearch() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        val query = neonInput("Nome da música, artista ou álbum")
        content.addView(query, providerButtonParams())
        content.addView(neonAction("Audius • faixas com download habilitado") {
            val term = query.text.toString().trim()
            if (term.isBlank()) query.error = "Digite uma música ou artista" else searchAudius(term)
        }, providerButtonParams())
        content.addView(neonAction("Jamendo • catálogo licenciado") {
            val term = query.text.toString().trim()
            if (term.isBlank()) query.error = "Digite uma música ou artista" else askJamendoClientId(term)
        }, providerButtonParams())
        content.addView(neonAction("SoundCloud • pesquisar") {
            openMusicProviderSearch("https://soundcloud.com/search/sounds?q=", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("4shared • pesquisar") {
            openSiteSearch("4shared.com", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("Palco MP3 • pesquisar") {
            openSiteSearch("palcomp3.com", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("Sua Música • pesquisar") {
            openSiteSearch("suamusica.com.br", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("Botapagodao.net • pesquisar") {
            openSiteSearch("botapagodao.net", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("Junior do Cavaco • pesquisar") {
            openSiteSearch("junior do cavaco", query.text.toString())
        }, providerButtonParams())
        content.addView(neonAction("Catálogo de músicas licenciadas") {
            val term = query.text.toString().trim()
            if (term.isBlank()) query.error = "Digite uma música ou artista"
            else searchLicensedAudio(term)
        }, providerButtonParams())
        content.addView(TextView(this).apply {
            text = "As plataformas abrem para pesquisar e ouvir. O download só fica disponível quando a própria fonte oferece o arquivo e autoriza seu uso."
            textSize = 11f
            setTextColor(0xFFBFA8CC.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        AlertDialog.Builder(this).setTitle("Pesquisar músicas").setView(content)
            .setNegativeButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun providerButtonParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(9) }

    private fun openSiteSearch(site: String, rawTerm: String) {
        val term = rawTerm.trim()
        if (term.isBlank()) {
            Toast.makeText(this, "Digite o nome da música ou artista.", Toast.LENGTH_SHORT).show()
            return
        }
        val encoded = URLEncoder.encode(term, "UTF-8")
        val target = when (site.lowercase()) {
            "4shared.com" -> "https://www.4s.io/web/q?category=1&q=$encoded"
            "palcomp3.com" -> "https://www.palcomp3.com.br/busca.php?tipo=2&q=$encoded"
            else -> {
                val query = if (site == "junior do cavaco") "Junior do Cavaco $term" else "site:$site $term"
                "https://www.google.com/search?q=" + URLEncoder.encode(query, "UTF-8")
            }
        }
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
    }

    private fun openMusicProviderSearch(baseUrl: String, rawTerm: String) {
        val term = rawTerm.trim()
        if (term.isBlank()) {
            Toast.makeText(this, "Digite o nome da música ou artista.", Toast.LENGTH_SHORT).show()
            return
        }
        val target = baseUrl + URLEncoder.encode(term, "UTF-8")
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
    }

    private data class LicensedAudio(
        val title: String, val creator: String, val license: String,
        val licenseUrl: String, val audioUrl: String, val landingUrl: String,
        val fileType: String, val provider: String = "Catálogo licenciado"
    )

    private fun showLicensedMusicSearch() = showMusicProvidersSearch()

    private fun searchAudius(term: String) {
        Toast.makeText(this, "Buscando faixas no Audius...", Toast.LENGTH_SHORT).show()
        Thread {
            var failure: String? = null
            val results = mutableListOf<LicensedAudio>()
            try {
                val endpoint = URL("https://api.audius.co/v1/tracks/search?query=" +
                    URLEncoder.encode(term, "UTF-8") + "&limit=25&only_downloadable=true")
                val connection = endpoint.openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 25000
                connection.setRequestProperty("Accept", "application/json")
                try {
                    if (connection.responseCode !in 200..299) throw Exception("Audius respondeu HTTP ${connection.responseCode}")
                    val payload = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    val array = payload.optJSONArray("data")
                    if (array != null) for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val downloadable = item.optBoolean("is_downloadable", false)
                        if (id.isBlank() || !downloadable) continue
                        val user = item.optJSONObject("user")
                        val page = item.optString("permalink").ifBlank { "https://audius.co" }
                        results.add(LicensedAudio(
                            item.optString("title").ifBlank { "Faixa sem título" },
                            user?.optString("name").orEmpty().ifBlank { "Artista Audius" },
                            item.optString("license").ifBlank { "Download liberado pelo Audius" },
                            item.optString("license_url"),
                            "https://api.audius.co/v1/tracks/$id/download",
                            page,
                            "mp3",
                            "Audius"
                        ))
                    }
                } finally { connection.disconnect() }
            } catch (e: Exception) { failure = e.message ?: "Falha ao consultar Audius." }
            runOnUiThread {
                when {
                    failure != null -> Toast.makeText(this, "Audius: $failure", Toast.LENGTH_LONG).show()
                    results.isEmpty() -> Toast.makeText(this, "Nenhuma faixa com download liberado foi encontrada no Audius.", Toast.LENGTH_LONG).show()
                    else -> showLicensedAudioResults(results)
                }
            }
        }.start()
    }

    private fun askJamendoClientId(term: String) {
        val saved = prefs.getString("jamendo_client_id", "").orEmpty()
        val field = neonInput("Client ID do aplicativo Jamendo")
        field.setText(saved)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0xFF000000.toInt())
            addView(TextView(this@MainActivity).apply {
                text = "O Jamendo exige um Client ID gratuito de desenvolvedor. Cadastre o aplicativo em developer.jamendo.com e cole o código aqui. Ele ficará salvo neste aparelho."
                textSize = 12f
                setTextColor(0xFFD8C5E8.toInt())
            })
            addView(field, providerButtonParams())
        }
        AlertDialog.Builder(this).setTitle("Conectar ao Jamendo")
            .setView(content)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Pesquisar") { _, _ ->
                val clientId = field.text.toString().trim()
                if (clientId.isBlank()) Toast.makeText(this, "Informe o Client ID do Jamendo.", Toast.LENGTH_LONG).show()
                else {
                    prefs.edit().putString("jamendo_client_id", clientId).apply()
                    searchJamendo(term, clientId)
                }
            }.show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun searchJamendo(term: String, clientId: String) {
        Toast.makeText(this, "Buscando faixas no Jamendo...", Toast.LENGTH_SHORT).show()
        Thread {
            var failure: String? = null
            val results = mutableListOf<LicensedAudio>()
            try {
                val endpoint = URL("https://api.jamendo.com/v3.0/tracks/?client_id=" +
                    URLEncoder.encode(clientId, "UTF-8") + "&format=json&limit=25&search=" +
                    URLEncoder.encode(term, "UTF-8") + "&audioformat=mp32&audiodlformat=mp32")
                val connection = endpoint.openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 25000
                connection.setRequestProperty("Accept", "application/json")
                try {
                    if (connection.responseCode !in 200..299) throw Exception("Jamendo respondeu HTTP ${connection.responseCode}")
                    val payload = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    val array = payload.optJSONArray("results")
                    if (array != null) for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        if (!item.optBoolean("audiodownload_allowed", false)) continue
                        val audioUrl = item.optString("audiodownload")
                        if (!audioUrl.startsWith("https://")) continue
                        results.add(LicensedAudio(
                            item.optString("name").ifBlank { "Faixa sem título" },
                            item.optString("artist_name").ifBlank { "Artista Jamendo" },
                            item.optString("license_ccurl").ifBlank { "Licença Jamendo" },
                            item.optString("license_ccurl"),
                            audioUrl,
                            item.optString("shareurl"),
                            "mp3",
                            "Jamendo"
                        ))
                    }
                } finally { connection.disconnect() }
            } catch (e: Exception) { failure = e.message ?: "Falha ao consultar Jamendo." }
            runOnUiThread {
                when {
                    failure != null -> Toast.makeText(this, "Jamendo: $failure", Toast.LENGTH_LONG).show()
                    results.isEmpty() -> Toast.makeText(this, "Nenhuma faixa com download permitido pelo artista foi encontrada no Jamendo.", Toast.LENGTH_LONG).show()
                    else -> showLicensedAudioResults(results)
                }
            }
        }.start()
    }

    private fun searchLicensedAudio(term: String) {
        Toast.makeText(this, "Pesquisando no serviço SAMUSIC...", Toast.LENGTH_SHORT).show()
        Thread {
            var failure: String? = null
            val results = mutableListOf<LicensedAudio>()
            try {
                val endpoint = URL("https://tpnpmfvplkkomzgkzivk.supabase.co/functions/v1/samusic-audio")
                val connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 25000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("apikey", "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                    setRequestProperty("Authorization", "Bearer sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc")
                }
                try {
                    val payload = JSONObject().put("action", "search").put("query", term).toString()
                    connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    if (connection.responseCode !in 200..299) {
                        val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                        throw Exception(JSONObject(errorBody).optString("error").ifBlank { "Serviço respondeu HTTP ${connection.responseCode}" })
                    }
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val array = JSONObject(body).optJSONArray("results")
                    if (array != null) for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        results.add(LicensedAudio(
                            item.optString("title").ifBlank { "Faixa sem título" },
                            item.optString("artist").ifBlank { "Autor não informado" },
                            item.optString("license"),
                            item.optString("license_url"),
                            item.optString("audio_url"),
                            item.optString("source_page"),
                            item.optString("file_type")
                        ))
                    }
                } finally { connection.disconnect() }
            } catch (e: Exception) {
                failure = e.message ?: "Falha ao consultar o serviço SAMUSIC."
            }
            runOnUiThread {
                when {
                    failure != null -> Toast.makeText(this, "Não foi possível pesquisar: $failure", Toast.LENGTH_LONG).show()
                    results.isEmpty() -> Toast.makeText(this, "Nenhuma faixa autorizada encontrada. Tente outro termo.", Toast.LENGTH_LONG).show()
                    else -> showLicensedAudioResults(results)
                }
            }
        }.start()
    }

    private fun showLicensedAudioResults(results: List<LicensedAudio>) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        results.forEach { track ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = neonCard()
            }
            card.addView(TextView(this).apply {
                text = track.title
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
            })
            card.addView(TextView(this).apply {
                text = "Fonte: ${track.provider}\nArtista: ${track.creator}\nLicença: ${track.license}"
                textSize = 12f
                setTextColor(0xFFD8C5E8.toInt())
                setPadding(0, dp(4), 0, dp(8))
            })
            card.addView(neonAction("Baixar para a biblioteca") { downloadLicensedAudio(track) })
            card.addView(neonAction("Ver licença e origem") {
                val page = track.landingUrl.ifBlank { track.licenseUrl }
                if (page.startsWith("https://")) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
                else Toast.makeText(this, "Informações da licença indisponíveis.", Toast.LENGTH_SHORT).show()
            }.apply { textSize = 12f; setPadding(dp(8), dp(8), dp(8), dp(8)) })
            content.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) })
        }
        AlertDialog.Builder(this).setTitle("${results.size} músicas encontradas")
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun downloadLicensedAudio(track: LicensedAudio) {
        try {
            val safeTitle = track.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(70).ifBlank { "SAMUSIC-audio" }
            val extension = if (track.fileType == "mpeg") "mp3" else track.fileType
            val request = DownloadManager.Request(Uri.parse(track.audioUrl)).apply {
                setTitle(track.title)
                setDescription("Download autorizado • ${track.provider} • ${track.license}")
                setMimeType("audio/$extension")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "SAMUSIC/Downloads/$safeTitle.$extension")
                setAllowedOverMetered(true)
                setAllowedOverRoaming(false)
            }
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = manager.enqueue(request)
            val history = org.json.JSONArray(prefs.getString("download_history", "[]") ?: "[]")
            history.put(JSONObject()
                .put("id", downloadId)
                .put("title", track.title)
                .put("artist", track.creator)
                .put("license", track.license)
                .put("file", "Música/SAMUSIC/$safeTitle.$extension")
                .put("date", System.currentTimeMillis()))
            prefs.edit().putString("download_history", history.toString()).apply()
            Toast.makeText(this, "Download iniciado. Acompanhe o progresso na notificação ou no histórico.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível iniciar o download: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showDownloadHistory() {
        val history = org.json.JSONArray(prefs.getString("download_history", "[]") ?: "[]")
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        if (history.length() == 0) {
            content.addView(TextView(this).apply {
                text = "Nenhum download realizado ainda."
                setTextColor(0xFFD8C5E8.toInt())
                setPadding(0, dp(12), 0, dp(12))
            })
        }
        for (i in history.length() - 1 downTo 0) {
            val item = history.optJSONObject(i) ?: continue
            val id = item.optLong("id")
            val query = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).query(
                DownloadManager.Query().setFilterById(id)
            )
            var status = "Na fila"
            var progress = 0
            query.use { cursor ->
                if (cursor.moveToFirst()) {
                    val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val currentCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val state = if (statusCol >= 0) cursor.getInt(statusCol) else -1
                    val total = if (totalCol >= 0) cursor.getLong(totalCol) else -1L
                    val current = if (currentCol >= 0) cursor.getLong(currentCol) else 0L
                    progress = if (total > 0) ((current * 100) / total).toInt() else 0
                    status = when (state) {
                        DownloadManager.STATUS_SUCCESSFUL -> "Concluído"
                        DownloadManager.STATUS_RUNNING -> "Baixando • $progress%"
                        DownloadManager.STATUS_PENDING -> "Aguardando"
                        DownloadManager.STATUS_PAUSED -> "Pausado"
                        DownloadManager.STATUS_FAILED -> "Falhou"
                        else -> "Indisponível"
                    }
                } else status = "Registro antigo"
            }
            content.addView(TextView(this).apply {
                text = "${item.optString("title")}\n${item.optString("artist")} • $status\n${item.optString("file")}"
                textSize = 13f
                setTextColor(0xFFF4E9FF.toInt())
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = neonCard()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        AlertDialog.Builder(this).setTitle("Histórico de downloads").setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Atualizar", null).setNegativeButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
                getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun showYoutubeImportDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        val query = neonInput("Nome da música, cantor ou álbum")
        val link = neonInput("Cole aqui o link do YouTube")
        content.addView(TextView(this).apply {
            text = "Pesquise no YouTube e cole o link abaixo."
            textSize = 13f
            setTextColor(0xFFD8C5E8.toInt())
            setPadding(0, 0, 0, dp(10))
        })
        content.addView(query, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) })
        content.addView(neonAction("Pesquisar no YouTube") {
            val term = query.text.toString().trim()
            if (term.isBlank()) {
                query.error = "Digite o nome da música ou artista"
            } else {
                val searchUri = Uri.parse("https://www.youtube.com/results?search_query=" + android.net.Uri.encode(term))
                try { startActivity(Intent(Intent.ACTION_VIEW, searchUri)) }
                catch (_: Exception) { Toast.makeText(this, "Não foi possível abrir o YouTube.", Toast.LENGTH_SHORT).show() }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        content.addView(link, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        content.addView(neonAction("Converter") {
            val pasted = link.text.toString().trim()
            if (pasted.isBlank() || !(pasted.contains("youtube.com/") || pasted.contains("youtu.be/"))) {
                link.error = "Cole um link válido do YouTube"
            } else {
                Toast.makeText(this, "O SAMUSIC não baixa nem extrai áudio diretamente de links do YouTube. Use Extrair de arquivos para importar uma mídia disponível no aparelho.", Toast.LENGTH_LONG).show()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(this).setTitle("Converter do YouTube").setView(content)
            .setNegativeButton("Fechar", null).show().apply {
                window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
                getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
            }
    }

    private fun chooseAudioFiles() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(picker, requestCodeWhatsApp)
    }

    @Deprecated("Use Activity Result APIs in a future update")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestCodeTrash) {
            if (resultCode == RESULT_OK) {
                if (pendingTrashUris.isNotEmpty()) {
                    val removed = ArrayList(pendingTrashUris)
                    startService(Intent(this, PlaybackService::class.java).apply {
                        action = PlaybackService.ACTION_REMOVE_TRACKS
                        putStringArrayListExtra(PlaybackService.EXTRA_REMOVE_URIS, removed)
                    })
                    if (currentTrack?.uri?.toString()?.let { it in pendingTrashUris } == true) {
                        currentTrack = null
                        miniPanel.visibility = android.view.View.GONE
                        nowPlaying.text = "Escolha uma música para começar"
                        pagePlayerTitle?.text = "♫ Escolha uma música"
                    }
                    pendingTrashUris = emptyList()
                }
                loadTracks()
                if (pendingTrashBinRefresh) {
                    pendingTrashBinRefresh = false
                    trashDialog?.dismiss()
                    showTrashBin()
                }
                Toast.makeText(this, "Operação da lixeira concluída.", Toast.LENGTH_SHORT).show()
            } else {
                pendingTrashUris = emptyList()
                pendingTrashBinRefresh = false
                Toast.makeText(this, "Operação cancelada. A música não foi movida.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == requestCodeProfilePhoto) {
            val photoUri = data.data ?: return
            try {
                contentResolver.takePersistableUriPermission(photoUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            prefs.edit().putString("profile_photo", photoUri.toString()).apply()
            loadProfilePhoto()
            Toast.makeText(this, "Foto do perfil atualizada.", Toast.LENGTH_SHORT).show()
        } else if (requestCode == requestCodeVideoToMp3) {
            val videoUri = data.data ?: return
            try { contentResolver.takePersistableUriPermission(videoUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            showVideoMp3Details(videoUri)
        } else if (requestCode == requestCodeVideoFolder) {
            val tree = data.data ?: return
            try { contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) { }
            val folderName = android.provider.DocumentsContract.getTreeDocumentId(tree).substringAfterLast(":").ifBlank { "Pasta escolhida" }
            prefs.edit().putString("video_mp3_folder_uri", tree.toString()).putString("video_mp3_folder_name", folderName).apply()
            pendingVideoUri?.let { showVideoMp3Details(it) }
        } else if (requestCode == requestCodeWhatsApp) {
            val selected = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri)
            } ?: data.data?.let { selected.add(it) }
            selected.distinct().forEach { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: Exception) { }
                val metadata = MediaMetadataRetriever()
                val pair = try {
                    metadata.setDataSource(this, uri)
                    val rawTitle = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    val rawArtist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    val displayName = queryDisplayName(uri)
                    val fileTitle = displayName.substringBeforeLast('.', displayName).trim()
                    val genericName = fileTitle.matches(Regex("(?i)(WA|AUD|PTT|AUDIO|VID)[-_ ]?\\d{2,}.*")) ||
                        fileTitle.matches(Regex("\\d{6,}"))
                    val metadataTitle = rawTitle?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                    val metadataArtist = rawArtist?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                    Pair(metadataTitle ?: fileTitle.takeUnless { genericName }.orEmpty(),
                        metadataArtist.orEmpty())
                } catch (_: Exception) {
                    val fileTitle = queryDisplayName(uri).substringBeforeLast('.', "").trim()
                    val genericName = fileTitle.matches(Regex("(?i)(WA|AUD|PTT|AUDIO|VID)[-_ ]?\\d{2,}.*")) ||
                        fileTitle.matches(Regex("\\d{6,}"))
                    Pair(fileTitle.takeUnless { genericName }.orEmpty(), "")
                } finally {
                    try { metadata.release() } catch (_: Exception) { }
                }
                importQueue.add(Triple(uri, pair.first, pair.second))
            }
            processNextImport()
        } else if (requestCode == requestCodeSaveAudio) {
            if (data.data == null) { pendingTransfer = null; processNextImport(); return }
            val source = pendingTransfer
            pendingTransfer = null
            if (source == null) return
            try {
                contentResolver.openInputStream(source.first).use { input ->
                    contentResolver.openOutputStream(data.data!!, "w").use { output ->
                        if (input == null || output == null) throw IllegalStateException("Não foi possível abrir o arquivo.")
                        input.copyTo(output)
                    }
                }
                tracks.add(Track(importedId--, source.second, source.third, emptySet(), "Áudios transferidos", data.data!!))
                selectedFolder = "Áudios transferidos"
                renderFolderFilters()
                renderGenreFilters()
                renderTracks()
                nowPlaying.text = "Transferido: ${source.second} — ${source.third}"
                Toast.makeText(this, "Áudio transferido sem apagar o original.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Falha na transferência: ${e.message ?: "erro desconhecido"}", Toast.LENGTH_LONG).show()
            }
            processNextImport()
        }
    }

    private fun processNextImport() {
        val source = importQueue.removeFirstOrNull()
        if (source == null) {
            if (tracks.isNotEmpty()) {
                renderFolderFilters()
                renderGenreFilters()
                renderTracks()
            }
            return
        }
        val duplicate = source.second.isNotBlank() && source.third.isNotBlank() && tracks.any {
            it.title.equals(source.second, ignoreCase = true) &&
                it.artist.equals(source.third, ignoreCase = true)
        }
        val titleInput = EditText(this).apply { setText(source.second); hint = "Digite o título da música" }
        val artistInput = EditText(this).apply { setText(source.third); hint = "Digite o nome do intérprete" }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(titleInput)
            addView(artistInput)
        }
        val missing = source.second.isBlank() || source.third.isBlank()
        val message = when {
            duplicate -> "Já existe uma faixa com este título e intérprete. Edite o título ou o intérprete para liberar a transferência."
            missing -> "Não foi possível identificar todos os dados nos metadados. Informe o título e o intérprete; o SAMUSIC não vai adivinhar."
            else -> "Dados identificados pelos metadados. Confirme antes de transferir. O original será preservado."
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (duplicate) "Possível música duplicada" else "Confirmar áudio")
            .setMessage(message)
            .setView(form)
            .setNegativeButton("Cancelar") { _, _ -> processNextImport() }
            .setPositiveButton("Transferir", null)
            .create()
        dialog.setOnShowListener {
            val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            button.isEnabled = !duplicate && titleInput.text.toString().isNotBlank() && artistInput.text.toString().isNotBlank()
            val watcher = object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val changed = !titleInput.text.toString().trim().equals(source.second, true) ||
                        !artistInput.text.toString().trim().equals(source.third, true)
                    button.isEnabled = titleInput.text.toString().isNotBlank() &&
                        artistInput.text.toString().isNotBlank() && (!duplicate || changed)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            }
            titleInput.addTextChangedListener(watcher)
            artistInput.addTextChangedListener(watcher)
            button.setOnClickListener {
                val title = titleInput.text.toString().trim()
                val artist = artistInput.text.toString().trim()
                pendingTransfer = Triple(source.first, title, artist)
                val extension = queryDisplayName(source.first).substringAfterLast('.', "mp3")
                    .takeIf { it.length in 2..6 } ?: "mp3"
                val create = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_TITLE, "$title - $artist.$extension")
                }
                dialog.dismiss()
                startActivityForResult(create, requestCodeSaveAudio)
            }
        }
        dialog.show()
    }

    private fun queryDisplayName(uri: Uri): String {
        var name = "Áudio importado"
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        return name
    }

    private fun loadTracks() {
        tracks.clear()
        val genresByTrack = mutableMapOf<Long, MutableSet<String>>()
        contentResolver.query(
            MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME),
            null, null,
            "${MediaStore.Audio.Genres.NAME} COLLATE NOCASE ASC"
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
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.IS_MUSIC
        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) arrayOf(MediaStore.MediaColumns.RELATIVE_PATH) else emptyArray()
        contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val relativePathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val isMusicColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() } ?: "Faixa sem título"
                val artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: "Artista desconhecido"
                val path = cursor.getString(pathColumn).orEmpty()
                val relativePath = if (relativePathColumn >= 0) cursor.getString(relativePathColumn).orEmpty() else ""
                val folder = canonicalFolderName(listOf(relativePath, path).filter { it.isNotBlank() }.joinToString("/").ifBlank { "Pasta desconhecida" })
                val rawGenres = genresByTrack[id]?.toSet().orEmpty()
                val inferred = inferredGenre(title, artist, folder)
                val foundGenres = inferred?.let { setOf(it) }
                    ?: rawGenres.map { canonicalGenre(it) }.toSet()
                val trackUri = ContentUris.withAppendedId(collection, id)
                val customGenre = genreMap().optString(trackUri.toString(), "")
                val finalGenres = if (customGenre.isNotBlank()) setOf(customGenre) else foundGenres
                val album = cursor.getString(albumColumn)?.takeIf { it.isNotBlank() } ?: "Álbum desconhecido"
                val isMusic = cursor.getInt(isMusicColumn) != 0
                tracks.add(Track(id, title, artist, finalGenres, folder, trackUri, album, isMusic))
            }
        }

        val availableGenres = tracks.flatMap { it.genres }.distinct()
        if (selectedGenre != "Todos" && selectedGenre !in availableGenres && selectedGenre != "Sem gênero") selectedGenre = "Todos"
        if (libraryMode !in listOf("Minhas músicas", "Áudios do WhatsApp", "Playlists", "Faixas", "Favoritos", "Artistas", "Álbuns", "Mais tocadas", "Pasta SAMUSIC")) libraryMode = "Minhas músicas"
        renderLibraryFilters()
        renderGenreFilters()
        renderTracks()
        nowPlaying.text = if (tracks.isEmpty()) "Nenhuma música encontrada no aparelho"
            else "${tracks.size} música(s) encontrada(s)"
    }

    private fun runSamusicId() {
        if (tracks.isEmpty()) {
            Toast.makeText(this, "Atualize a biblioteca antes de identificar.", Toast.LENGTH_SHORT).show()
            loadTracks()
            return
        }
        val normalized = tracks.groupBy { track ->
            "${normalizeMusicText(track.title)}|${normalizeMusicText(track.artist)}"
        }
        val duplicates = normalized.values.filter { group ->
            group.size > 1 && group.first().title != "Faixa sem título" &&
                group.first().artist != "Artista desconhecido"
        }
        val unnamed = tracks.filter { track ->
            track.title.equals("Faixa sem título", true) ||
                track.artist.equals("Artista desconhecido", true) ||
                track.album.equals("Álbum desconhecido", true)
        }
        val duplicateLines = duplicates.flatMap { group ->
            listOf("DUPLICADA • ${group.first().title} — ${group.first().artist}") +
                group.map { "   • ${it.folder} / ${it.album}" }
        }
        val unnamedLines = unnamed.map { track ->
            val missing = mutableListOf<String>()
            if (track.title.equals("Faixa sem título", true)) missing.add("título")
            if (track.artist.equals("Artista desconhecido", true)) missing.add("intérprete")
            if (track.album.equals("Álbum desconhecido", true)) missing.add("álbum")
            "SEM ${missing.joinToString("/")}: ${track.title} — ${track.artist}"
        }
        val report = buildString {
            append("SAMUSIC ID • RELATÓRIO LOCAL\n")
            append("Faixas analisadas: ${tracks.size}\n")
            append("Grupos com possível duplicidade: ${duplicates.size}\n")
            append("Faixas com metadados incompletos: ${unnamed.size}\n\n")
            if (duplicateLines.isNotEmpty()) {
                append("POSSÍVEIS DUPLICADAS\n")
                append(duplicateLines.joinToString("\n"))
                append("\n\n")
            }
            if (unnamedLines.isNotEmpty()) {
                append("PRECISAM DE IDENTIFICAÇÃO\n")
                append(unnamedLines.joinToString("\n"))
                append("\n\n")
            }
            if (duplicates.isEmpty() && unnamed.isEmpty()) append("Biblioteca identificada. Nenhuma duplicidade por título/intérprete encontrada.")
            append("\nOrganização por artista, álbum, gênero e pasta disponível na Biblioteca. Nenhum arquivo foi movido ou apagado.")
        }
        val content = TextView(this).apply {
            text = report
            textSize = 14f
            setTextColor(0xFFF4E9FF.toInt())
            setPadding(28, 12, 28, 12)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        AlertDialog.Builder(this)
            .setTitle("SAMUSIC ID")
            .setView(scroll)
            .setPositiveButton("Atualizar biblioteca") { _, _ -> loadTracks() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun normalizeMusicText(value: String): String =
        java.text.Normalizer.normalize(value.trim().lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()


    private fun canonicalGenre(raw: String): String {
        val n = normalizeMusicText(raw)
        val aliases = mapOf(
            "velhampb" to "MPB", "velho mpb" to "MPB", "velha mpb" to "MPB",
            "mpb" to "MPB", "brasileira" to "MPB", "alceu valenca" to "MPB", "almir sater" to "MPB",
            "alternativo" to "Arrocha", "nstanzinho" to "Arrocha",
            "artist" to "Pagode", "sound track" to "Pagode", "soundtrack" to "Pagode",
            "blues" to "Blues", "ac e music" to "Axé music", "ace music" to "Axé music", "axe music" to "Axé music",
            "carnaval" to "Axé music", "brazil" to "Axé music", "e o tchan" to "Axé music",
            "classical" to "Classical", "classical music" to "Classical", "volun" to "Classical",
            "country" to "Sertanejo", "cowtry" to "Sertanejo", "sertanejo" to "Sertanejo",
            "crist" to "Gospel", "gospel" to "Gospel", "gospel romantico" to "Gospel",
            "religiosas" to "Gospel", "religiosa" to "Gospel", "musica religiosa" to "Gospel",
            "desconhecido" to "Gospel",
            "forro" to "Forró", "forro das antigas" to "Forró", "mastuz com leite" to "Forró", "mastruz com leite" to "Forró", "limao com mel" to "Forró",
            "hip hop" to "Hip-Hop", "rap hip hop" to "Rap", "fat joe" to "Hip-Hop",
            "rap" to "Rap",
            "bar ao vermelho" to "Rock", "barao vermelho" to "Rock", "jota quest" to "Rock", "word" to "Rock", "rock" to "Rock",
            "samba" to "Pagode", "samba e pagode" to "Pagode", "pagode" to "Pagode", "pagodes" to "Pagode",
            "exalta samba" to "Pagode", "pique novo" to "Pagode",
            "axe" to "Axé music", "netinho" to "Axé music",
            "other" to "Outros", "unknown" to "Sertanejo"
        )
        return aliases[n] ?: raw.trim().replaceFirstChar { it.uppercase() }
    }

    private fun inferredGenre(title: String, artist: String, folder: String): String? {
        val t = normalizeMusicText(title)
        val a = normalizeMusicText(artist.split(Regex("(?i)\\b(feat|ft|participacao|part)\\b")).first())
        val f = normalizeMusicText(folder)
        val titleMap = mapOf(
            "loucur a do teu coracao" to "Pagode",
            "loucura do teu coracao" to "Pagode",
            "fazendo paixao" to "Pagode",
            "amar e" to "Pop",
            "teu olhar" to "Pagode",
            "se eu te pego eu te envergo" to "Pagode",
            "de volta pro aconchego" to "MPB",
            "pra vc acreditar" to "Pagode",
            "gostoso demais" to "Axé music",
            "where is the love" to "Hip-Hop romântico"
        )
        titleMap.entries.firstOrNull { (key, _) -> t.contains(normalizeMusicText(key)) }?.let { return it.value }
        val artistMap = mapOf(
            "ed sheeran" to "Internacional", "netinho" to "Axé music",
            "alceu valenca" to "MPB", "almir sater" to "MPB",
            "exalta samba" to "Pagode", "pique novo" to "Pagode",
            "fat joe" to "Hip-Hop", "jota quest" to "Rock",
            "barao vermelho" to "Rock", "mastruz com leite" to "Forró",
            "limao com mel" to "Forró", "e o tchan" to "Axé music",
            "nstanzinho" to "Arrocha"
        )
        artistMap.entries.firstOrNull { (key, _) -> a.contains(normalizeMusicText(key)) }?.let { return it.value }
        if (f == "desconhecido" || f == "unknown") return "Gospel"
        return null
    }

    private fun canonicalFolderName(path: String): String {
        val segments = path.replace('\\', '/').split("/").filter { it.isNotBlank() }
        val normalizedSegments = segments.map { normalizeMusicText(it) }
        val normalizedPath = normalizedSegments.joinToString(" ")
        val folder = normalizedSegments.lastOrNull().orEmpty()

        // Identifica a origem real do arquivo, sem confundir pastas com gêneros musicais.
        if (normalizedPath.contains("whatsapp")) return "Áudios do WhatsApp"
        if (normalizedPath.contains("editada") || normalizedPath.contains("edited") || normalizedPath.contains("edits")) return "Músicas editadas"
        if (normalizedPath.contains("bluetooth")) return "Bluetooth"
        if (normalizedPath.contains("telegram")) return "Telegram"
        if (normalizedPath.contains("download") || normalizedPath.contains("baixado")) return "Downloads"
        if (normalizedPath.contains("gravador") || normalizedPath.contains("recordings") || normalizedPath.contains("recording") || normalizedPath.contains("voice recorder") || normalizedPath.contains("gravacoes")) return "Gravações"
        if (normalizedPath.contains("received") || normalizedPath.contains("recebidos") || normalizedPath.contains("transfer")) return "Áudios transferidos"
        if (folder in setOf("music", "musica", "musicas", "my music")) return "Músicas do aparelho"
        if (folder in setOf("audio", "audios")) return "Áudios do aparelho"

        return segments.lastOrNull()?.takeIf { it.isNotBlank() } ?: "Pasta desconhecida"
    }

    private fun belongsToAllMusic(track: Track): Boolean =
        track.folder != "Áudios do WhatsApp" && track.folder != "Músicas editadas"

    private fun transferWhatsAppAudio(track: Track) {
        try {
            val originalName = queryDisplayName(track.uri)
            val extension = originalName.substringAfterLast(".", "mp3").lowercase().takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp3"
            val safeTitle = (track.title + " - " + track.artist).replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(90).ifBlank { "Audio transferido" }
            val fileName = safeTitle + "." + extension
            val relativeFolder = Environment.DIRECTORY_MUSIC + "/SAMUSIC/Áudios transferidos"
            val values = android.content.ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.MIME_TYPE, contentResolver.getType(track.uri) ?: "audio/mpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SAMUSIC/Áudios transferidos")
                    if (!dir.exists()) dir.mkdirs()
                    put(MediaStore.Audio.Media.DATA, File(dir, fileName).absolutePath)
                }
            }
            val destination = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Não foi possível criar o arquivo na biblioteca.")
            try {
                val input = contentResolver.openInputStream(track.uri) ?: throw IllegalStateException("Não foi possível ler o áudio original.")
                val output = contentResolver.openOutputStream(destination, "w") ?: throw IllegalStateException("Não foi possível gravar a cópia.")
                input.use { source -> output.use { target -> source.copyTo(target) } }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val ready = android.content.ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    contentResolver.update(destination, ready, null, null)
                }
            } catch (error: Exception) {
                contentResolver.delete(destination, null, null)
                throw error
            }
            val newId = destination.lastPathSegment?.toLongOrNull() ?: importedId--
            tracks.add(Track(newId, track.title, track.artist, track.genres, "Áudios transferidos", destination, track.album))
            selectedFolder = "Áudios transferidos"
            renderFolderFilters()
            renderGenreFilters()
            renderTracks()
            Toast.makeText(this, "Áudio copiado para Áudios transferidos. O original do WhatsApp foi preservado.", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            Toast.makeText(this, "Não foi possível transferir o áudio: " + (error.message ?: "erro desconhecido"), Toast.LENGTH_LONG).show()
        }
    }

    private fun openLibraryPage(label: String) {
        libraryDialog?.dismiss()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(10))
            setBackgroundColor(0xFF101018.toInt())
        }
        val pageHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(0xFFCE55FF.toInt())
            setPadding(dp(4), 0, dp(18), 0)
            setOnClickListener { libraryDialog?.dismiss() }
        }
        pageHeader.addView(back)
        pageHeader.addView(TextView(this).apply {
            text = if (label == "Pasta SAMUSIC") "PASTA SAMUSIC" else label.uppercase()
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xFFF4E9FF.toInt())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        page.addView(pageHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        pageSearchInput = EditText(this).apply {
            hint = "⌕  Pesquisar nesta pasta"
            setSingleLine(true)
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB99ACF.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackground(neonCard())
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderTracks() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        page.addView(pageSearchInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) })

        val pageScroll = ScrollView(this).apply { isFillViewport = false }
        val pageTracks = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pageScroll.addView(pageTracks)
        page.addView(pageScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val fixedFooter = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF21182D.toInt())
                setStroke(dp(1), 0xFFB64DFF.toInt())
                cornerRadius = dp(14).toFloat()
            }
        }
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        pageModeButtons.clear()
        listOf("↻¹" to "1×", "∞" to "EVER", "↻" to "ALL", "⤮" to "ALEATÓRIO").forEach { (symbol, mode) ->
            val modeButton = TextView(this).apply {
                text = symbol
                tag = mode
                textSize = 23f
                gravity = Gravity.CENTER
                setOnClickListener {
                    if (mode == "ALEATÓRIO") {
                        playbackMode = if (playbackMode == "ALEATÓRIO") "ALL" else "ALEATÓRIO"
                        if (playbackMode == "ALEATÓRIO") {
                            if (currentTrack == null) playRandomFromCurrentList()
                            else startService(Intent(this@MainActivity, PlaybackService::class.java)
                                .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, "ALEATÓRIO"))
                        } else startService(Intent(this@MainActivity, PlaybackService::class.java)
                            .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, "ALL"))
                    } else {
                        playbackMode = mode
                        startService(Intent(this@MainActivity, PlaybackService::class.java)
                            .setAction(PlaybackService.ACTION_SET_MODE).putExtra(PlaybackService.EXTRA_MODE, mode))
                    }
                    prefs.edit().putString("playback_mode", playbackMode).apply()
                    refreshPlaybackModeButtons()
                }
            }
            pageModeButtons.add(modeButton)
            modeRow.addView(modeButton, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        refreshPlaybackModeButtons()
        fixedFooter.addView(modeRow)
        val playerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pagePlayerTitle = TextView(this).apply {
            text = currentTrack?.let { "♫ ${it.title} — ${it.artist}" } ?: "♫ Escolha uma música"
            textSize = 12f
            maxLines = 1
            setTextColor(0xFFF4E9FF.toInt())
        }
        playerRow.addView(pagePlayerTitle, LinearLayout.LayoutParams(0, dp(46), 1f))
        listOf("⏮", "⏯", "⏭").forEachIndexed { index, symbol ->
            playerRow.addView(TextView(this).apply {
                text = symbol
                textSize = 25f
                gravity = Gravity.CENTER
                setTextColor(0xFFCE55FF.toInt())
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener {
                    when (index) {
                        0 -> playRelative(-1)
                        1 -> togglePlayback()
                        2 -> playRelative(1)
                    }
                }
            }, LinearLayout.LayoutParams(dp(42), dp(46)))
        }
        fixedFooter.addView(playerRow)
        page.addView(fixedFooter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) })

        val dialog = android.app.Dialog(this)
        dialog.setContentView(page)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF101018.toInt()))
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.setOnDismissListener {
            list = homeList
            pagePlayerTitle = null
            pageSearchInput = null
            pageModeButtons.clear()
            libraryDialog = null
            renderTracks()
        }
        list = pageTracks
        libraryDialog = dialog
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        renderTracks()
    }

    private fun renderLibraryFilters() {
        if (!::libraryBar.isInitialized) return
        libraryBar.removeAllViews()
        librarySubBar.removeAllViews()
        if (::listHeading.isInitialized) listHeading.text = libraryMode.uppercase()

        val rows = listOf(
            listOf("Minhas músicas", "Favoritos", "Faixas"),
            listOf("Playlists", "Artistas", "Álbuns"),
            listOf("Áudios do WhatsApp", "Mais tocadas", "Pasta SAMUSIC")
        )
        rows.forEachIndexed { index, labels ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            labels.forEach { label ->
                val display = if (label == "Áudios do WhatsApp") "Áudios do\\nWhatsApp" else label
                val selectedMode = label
                row.addView(makeFilterChip(display, libraryMode == selectedMode) {
                    libraryMode = selectedMode
                    selectedGenre = "Todos"
                    selectedArtist = "Todos"
                    selectedAlbum = "Todos"
                    selectedPlaylist = ""
                    selectedFolder = "Todas as músicas"
                    if (::searchInput.isInitialized) searchInput.setText("")
                    if (::listHeading.isInitialized) listHeading.text = if (label == "Pasta SAMUSIC") "SAMUSIC" else label.uppercase()
                    renderLibraryFilters()
                    openLibraryPage(label)
                    when (label) {
                        "Playlists" -> showPlaylistPicker()
                        "Artistas" -> showArtistPicker()
                        "Álbuns" -> showAlbumPicker()
                        else -> renderTracks()
                    }
                }, libraryButtonParams())
            }
            libraryBar.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(5)
            })
        }
    }

    private fun libraryButtonParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
        marginStart = dp(4)
        marginEnd = dp(4)
    }

    private fun createPlaylist() {
        val nameInput = EditText(this).apply {
            hint = "Nome da playlist"
            setSingleLine(true)
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB99ACD.toInt())
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = neonCard()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundColor(0xFF15101D.toInt())
            addView(TextView(this@MainActivity).apply {
                text = "NOME DA PLAYLIST"
                textSize = 11f
                letterSpacing = 0.08f
                setTextColor(0xFFCE55FF.toInt())
                setPadding(0, 0, 0, dp(8))
            })
            addView(nameInput, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(TextView(this@MainActivity).apply {
                text = "As músicas exibidas na biblioteca serão adicionadas."
                textSize = 12f
                setTextColor(0xFFBFA9D0.toInt())
                setPadding(dp(2), dp(10), dp(2), 0)
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("＋ Criar playlist")
            .setView(content)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Criar", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(neonCard())
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(0xFFCE55FF.toInt())
                setOnClickListener {
                    val name = nameInput.text.toString().trim()
                    if (name.isBlank()) {
                        nameInput.error = "Digite um nome para a playlist"
                        return@setOnClickListener
                    }
                    val selected = tracks.filter { track ->
                        val query = searchInput.text.toString().trim()
                        (query.isBlank() || track.title.contains(query, true) || track.artist.contains(query, true)) &&
                            belongsToAllMusic(track) && (selectedFolder == "Todas as músicas" || effectiveFolder(track) == selectedFolder || track.folder == selectedFolder) &&
                            (selectedGenre == "Todos" || (selectedGenre == "Sem gênero" && track.genres.isEmpty()) || selectedGenre in track.genres)
                    }.map { it.uri.toString() }
                    if (selected.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Não há músicas para adicionar.", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val playlists = loadPlaylists()
                    if (playlists.containsKey(name)) {
                        nameInput.error = "Já existe uma playlist com esse nome"
                        return@setOnClickListener
                    }
                    playlists[name] = selected
                    savePlaylists(playlists)
                    libraryMode = "Playlists"
                    selectedPlaylist = name
                    renderLibraryFilters()
                    renderTracks()
                    Toast.makeText(this@MainActivity, "Playlist criada com ${selected.size} música(s).", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCEB9DF.toInt())
        }
        dialog.show()
    }

    private fun loadPlaylists(): MutableMap<String, List<String>> {
        val result = mutableMapOf<String, List<String>>()
        val json = org.json.JSONObject(prefs.getString("playlists", "{}") ?: "{}")
        val keys = json.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val array = json.optJSONArray(name) ?: continue
            result[name] = (0 until array.length()).map { array.optString(it) }
        }
        return result
    }

    private fun savePlaylists(playlists: Map<String, List<String>>) {
        val json = org.json.JSONObject()
        playlists.forEach { (name, uris) -> json.put(name, org.json.JSONArray(uris)) }
        prefs.edit().putString("playlists", json.toString()).apply()
    }

    private fun showArtistPicker() {
        val artists = tracks.filter { belongsToAllMusic(it) && when (selectedGenre) {
                "Sem gênero" -> it.genres.isEmpty()
                "Todos" -> true
                else -> selectedGenre in it.genres
            }
        }
            .map { it.artist.split(Regex("(?i)\\b(feat|ft|participacao|part)\\b")).first().trim() }
            .filter { it.isNotBlank() }.distinctBy { normalizeMusicText(it) }.sorted()
        if (artists.isEmpty()) return
        showNeonChoiceDialog("Escolher artista", listOf("Todos") + artists, selectedArtist) {
            selectedArtist = it
            renderTracks()
        }
    }

    private fun showAlbumPicker() {
        val albums = tracks.filter { belongsToAllMusic(it) }.map { it.album }.distinct().sorted()
        if (albums.isEmpty()) return
        showNeonChoiceDialog("Escolher álbum", listOf("Todos") + albums, selectedAlbum) {
            selectedAlbum = it
            renderTracks()
        }
    }

    private fun showNeonChoiceDialog(
        title: String,
        options: List<String>,
        selected: String,
        onChoose: (String) -> Unit
    ) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundColor(0xFF000000.toInt())
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            setBackgroundColor(0xFF000000.toInt())
            addView(content)
        }
        options.forEach { option ->
            val item = TextView(this).apply {
                text = option
                textSize = 15f
                setTextColor(if (option == selected) 0xFFFFFFFF.toInt() else 0xFFF4E9FF.toInt())
                setPadding(dp(16), dp(15), dp(16), dp(15))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (option == selected) 0xFF38204D.toInt() else 0xFF191321.toInt())
                    cornerRadius = dp(11).toFloat()
                    setStroke(dp(1), 0xFFCE55FF.toInt())
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    onChoose(option)
                    (parent as? android.view.ViewGroup)?.let { }
                    // Close the selection window after applying the filter.
                    (tag as? AlertDialog)?.dismiss()
                }
            }
            content.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton("Fechar", null)
            .create()
        for (i in 0 until content.childCount) content.getChildAt(i).tag = dialog
        dialog.show()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
        dialog.window?.setDimAmount(0.65f)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFCE55FF.toInt())
    }

    private fun showPlaylistPicker() {
        val names = loadPlaylists().keys.sorted()
        if (names.isEmpty()) {
            Toast.makeText(this, "Crie uma playlist primeiro.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Escolher playlist")
            .setItems(names.toTypedArray()) { _, which ->
                selectedPlaylist = names[which]
                renderTracks()
            }.show()
    }

    private fun createFolder() {
        val input=neonInput("Nome da pasta")
        AlertDialog.Builder(this).setTitle("Criar pasta").setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Criar"){_,_->
            val name=input.text.toString().trim()
            if(name.isNotBlank()){val names=customFolders();if(names.any{it.equals(name,true)})Toast.makeText(this,"Essa pasta já existe.",Toast.LENGTH_SHORT).show()
            else{names.add(name);prefs.edit().putStringSet("custom_folders",names).apply();selectedFolder=name;renderFolderFilters();renderTracks()}}
        }.show().apply{window?.setBackgroundDrawable(neonCard())}
    }
    private fun createGenreFolder() {
        val input=neonInput("Nome do gênero")
        AlertDialog.Builder(this).setTitle("Criar pasta de gênero").setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Criar"){_,_->
            val name=input.text.toString().trim()
            if(name.isNotBlank()){val names=prefs.getStringSet("custom_genres",emptySet()).orEmpty().toMutableSet();names.add(name)
            prefs.edit().putStringSet("custom_genres",names).apply();selectedGenre=name;renderGenreFilters();renderTracks()}
        }.show().apply{window?.setBackgroundDrawable(neonCard())}
    }
    private fun folderActions(name:String,custom:Boolean){
        val options=if(custom)arrayOf("Abrir","Renomear","Excluir")else arrayOf("Abrir")
        AlertDialog.Builder(this).setTitle(name).setItems(options){_,which->
            if(which==0){
                selectedFolder=name
                selectedGenre="Todos"
                selectedArtist="Todos"
                selectedAlbum="Todos"
                selectedPlaylist=""
                libraryMode="Todas as músicas"
                renderFolderFilters()
                renderGenreFilters()
                openLibraryPage(name)
            }
            if(custom&&which==1){
                val input=neonInput("Novo nome").apply{setText(name)}
                AlertDialog.Builder(this).setTitle("Renomear pasta").setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Salvar"){_,_->
                    val newer=input.text.toString().trim()
                    if(newer.isNotBlank()){val names=customFolders();names.remove(name);names.add(newer);val map=folderMap();val keys=map.keys();val changed=mutableListOf<String>()
                    while(keys.hasNext()){val k=keys.next();if(map.optString(k)==name)changed.add(k)};changed.forEach{map.put(it,newer)}
                    prefs.edit().putStringSet("custom_folders",names).putString("folder_assignments",map.toString()).apply()
                    if(selectedFolder==name)selectedFolder=newer;renderFolderFilters();renderTracks()}
                }.show().apply{window?.setBackgroundDrawable(neonCard())}
            }
            if(custom&&which==2)AlertDialog.Builder(this).setTitle("Excluir pasta").setMessage("Excluir a pasta? As músicas não serão apagadas e voltarão à origem.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Excluir"){_,_->
                    val names=customFolders();names.remove(name);val map=folderMap();val keys=map.keys();val remove=mutableListOf<String>()
                    while(keys.hasNext()){val k=keys.next();if(map.optString(k)==name)remove.add(k)};remove.forEach{map.remove(it)}
                    prefs.edit().putStringSet("custom_folders",names).putString("folder_assignments",map.toString()).apply()
                    if(selectedFolder==name)selectedFolder="Todas as músicas";renderFolderFilters();renderTracks()
                }.show().apply{window?.setBackgroundDrawable(neonCard())}
        }.show().apply{window?.setBackgroundDrawable(neonCard())}
    }
    private fun setTrackGenre(track:Track) {
        val genres=(tracks.flatMap{it.genres}+prefs.getStringSet("custom_genres",emptySet()).orEmpty()).distinct().sorted()
        val options=listOf("Sem gênero")+genres+listOf("＋ Criar gênero")
        AlertDialog.Builder(this).setTitle("Gênero da música").setItems(options.toTypedArray()){_,which->
            if(options[which]=="＋ Criar gênero"){
                val input=neonInput("Nome do gênero")
                AlertDialog.Builder(this).setTitle("Criar gênero").setView(input).setNegativeButton("Cancelar",null)
                    .setPositiveButton("Salvar"){_,_->
                        val name=input.text.toString().trim()
                        if(name.isNotBlank()){
                            val all=prefs.getStringSet("custom_genres",emptySet()).orEmpty().toMutableSet();all.add(name)
                            prefs.edit().putStringSet("custom_genres",all).apply()
                            val map=genreMap();map.put(track.uri.toString(),name);prefs.edit().putString("genre_assignments",map.toString()).apply()
                            loadTracks()
                        }
                    }.show().apply{window?.setBackgroundDrawable(neonCard())}
            }else{
                val map=genreMap()
                if(options[which]=="Sem gênero")map.remove(track.uri.toString())else map.put(track.uri.toString(),options[which])
                prefs.edit().putString("genre_assignments",map.toString()).apply();loadTracks()
            }
        }.show().apply{window?.setBackgroundDrawable(neonCard())}
    }

    private fun moveTrack(track:Track){
        val names=customFolders().toList().sorted()
        if(names.isEmpty()){Toast.makeText(this,"Crie uma pasta primeiro.",Toast.LENGTH_SHORT).show();return}
        AlertDialog.Builder(this).setTitle("Mover ${track.title}").setItems(names.toTypedArray()){_,which->
            val map=folderMap();map.put(track.uri.toString(),names[which]);prefs.edit().putString("folder_assignments",map.toString()).apply()
            selectedFolder=names[which];renderFolderFilters();renderTracks()
        }.show().apply{window?.setBackgroundDrawable(neonCard())}
    }
    private fun renderFolderFilters() {
        if(!::folderBar.isInitialized)return
        folderBar.removeAllViews()
        val rawNames = (listOf("Áudios transferidos") + tracks.map { it.folder } + customFolders()).distinct()
        val names = listOf("Áudios transferidos") + rawNames.filter { it != "Áudios transferidos" && it != "Todas as músicas" }.sorted()
        (names.take(1) + listOf("Todas as músicas") + names.drop(1)).forEach{name->
            val count=if(name=="Todas as músicas")tracks.count{belongsToAllMusic(it)}else tracks.count{effectiveFolder(it)==name||it.folder==name}
            val chip=makeFilterChip("$name ($count)",selectedFolder==name){
                selectedFolder=name
                selectedGenre="Todos"
                selectedArtist="Todos"
                selectedAlbum="Todos"
                selectedPlaylist=""
                libraryMode="Todas as músicas"
                renderFolderFilters()
                renderGenreFilters()
                renderTracks()
            }
            chip.setOnLongClickListener{folderActions(name,name in customFolders());true}
            folderBar.addView(chip,filterParams())
        }
    }

    private fun renderGenreFilters() {
        if (!::genreBar.isInitialized) return
        genreBar.removeAllViews()
        val musicTracks = tracks.filter { it.isMusic && it.folder != "Áudios do WhatsApp" && it.folder != "Músicas editadas" }
        val names = (musicTracks.flatMap { effectiveGenres(it) } + prefs.getStringSet("custom_genres", emptySet()).orEmpty()).distinct().sortedBy { it.lowercase() }
        val options = listOf("Todos") + names + if (musicTracks.any { effectiveGenres(it).isEmpty() }) listOf("Sem gênero") else emptyList()
        options.forEach { name ->
            val count = when (name) {
                "Todos" -> musicTracks.size
                "Sem gênero" -> musicTracks.count { effectiveGenres(it).isEmpty() }
                else -> musicTracks.count { name in effectiveGenres(it) }
            }
            genreBar.addView(makeFilterChip("$name ($count)", selectedGenre == name) {
                selectedGenre = name
                selectedArtist = "Todos"
                selectedAlbum = "Todos"
                selectedPlaylist = ""
                selectedFolder = "Todas as músicas"
                libraryMode = "Minhas músicas"
                if (::listHeading.isInitialized) listHeading.text = if (name == "Todos") "MINHAS MÚSICAS" else "GÊNERO: " + name.uppercase()
                renderFolderFilters()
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
            maxLines = 2
            minLines = 1
            gravity = Gravity.CENTER
            includeFontPadding = false
            textSize = 11f
            setPadding(dp(3), dp(4), dp(3), dp(4))
            setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFFD8C8E8.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (selected) 0xFF7040A0.toInt() else 0xFF292434.toInt())
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFFB64DFF.toInt())
            }
            setOnClickListener { action() }
        }

    private fun renderTracks() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val query = ((if (list !== homeList) pageSearchInput?.text?.toString() else null)
            ?: if (::searchInput.isInitialized) searchInput.text.toString() else "").trim()
        val normalizedQuery = normalizeMusicText(query)
        val favorites = prefs.getStringSet("favorites", emptySet()).orEmpty()
        val playCounts = JSONObject(prefs.getString("play_counts", "{}") ?: "{}")
        val history = org.json.JSONArray(prefs.getString("history", "[]") ?: "[]")
        val historyUris = (0 until history.length()).mapNotNull { history.optString(it).takeIf { value -> value.isNotBlank() } }.toSet()
        val historyOrder = (0 until history.length()).associate { history.optString(it) to it }
        val playlists = loadPlaylists()
        val filteredBase = tracks.filter { track ->
            val isRegularMusic = track.isMusic &&
                track.folder != "Áudios do WhatsApp" &&
                track.folder != "Músicas editadas" &&
                !track.folder.contains("editad", ignoreCase = true) &&
                !track.folder.contains("edited", ignoreCase = true)
            val inLibraryMode = when (libraryMode) {
                "Minhas músicas", "Faixas", "Artistas", "Álbuns" -> isRegularMusic
                "Áudios do WhatsApp" -> track.folder == "Áudios do WhatsApp"
                "Playlists" -> selectedPlaylist.isNotBlank() &&
                    track.uri.toString() in (playlists[selectedPlaylist] ?: emptyList())
                "Favoritos" -> track.uri.toString() in favorites
                "Mais tocadas" -> true
                "Pasta SAMUSIC" -> effectiveFolder(track).contains("SAMUSIC", ignoreCase = true) ||
                    track.folder.contains("SAMUSIC", ignoreCase = true)
                else -> false
            }
            val matchesGenre = when (selectedGenre) {
                "Todos" -> true
                "Sem gênero" -> effectiveGenres(track).isEmpty()
                else -> selectedGenre in effectiveGenres(track)
            }
            val matchesArtist = selectedArtist == "Todos" || track.artist.contains(selectedArtist, ignoreCase = true)
            val matchesAlbum = selectedAlbum == "Todos" || track.album.equals(selectedAlbum, ignoreCase = true)
            val matchesFolder = selectedFolder == "Todas as músicas" || effectiveFolder(track) == selectedFolder || track.folder == selectedFolder
            inLibraryMode && matchesFolder &&
                (libraryMode == "Favoritos" || libraryMode == "Mais tocadas" || libraryMode == "Pasta SAMUSIC" || matchesGenre) &&
                (libraryMode != "Artistas" || matchesArtist) &&
                (libraryMode != "Álbuns" || matchesAlbum) &&
                (libraryMode == "Favoritos" || libraryMode == "Mais tocadas" || libraryMode == "Pasta SAMUSIC" || libraryMode == "Artistas" || libraryMode == "Álbuns" || (matchesArtist && matchesAlbum)) && (
                normalizedQuery.isBlank() ||
                    normalizeMusicText(track.title).contains(normalizedQuery) ||
                    normalizeMusicText(displayedArtist(track)).contains(normalizedQuery) ||
                    normalizeMusicText(track.album).contains(normalizedQuery) ||
                    effectiveGenres(track).any { normalizeMusicText(it).contains(normalizedQuery) } ||
                    normalizeMusicText(track.folder).contains(normalizedQuery)
                )
        }
        val filtered = when (libraryMode) {
            "Mais tocadas" -> filteredBase
                .filter { playCounts.optInt(it.uri.toString(), 0) > 0 || it.uri.toString() in historyUris }
                .sortedWith(compareByDescending<Track> { playCounts.optInt(it.uri.toString(), 0) }
                    .thenBy { historyOrder[it.uri.toString()] ?: Int.MAX_VALUE })
            else -> filteredBase
        }
        visibleTracks = filtered.toMutableList()
        if (filtered.isEmpty()) {
            list.addView(TextView(this).apply {
                text = if (tracks.isEmpty()) "Nenhuma música encontrada no aparelho."
                    else "Nenhuma música nesta pasta, gênero ou pesquisa."
                setTextColor(0xFFB8B8C8.toInt())
                setPadding(0, 12, 0, 12)
            })
            return
        }
        renderSelectionToolbar()
        filtered.forEach { track ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(8), dp(6), dp(8))
                background = neonCard()
            }
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(android.R.drawable.ic_media_play)
                tag = track.uri.toString()
                artworkExecutor.execute {
                    val bitmap = try {
                        val mr = MediaMetadataRetriever()
                        mr.setDataSource(this@MainActivity, track.uri)
                        val bytes = mr.embeddedPicture
                        mr.release()
                        if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
                    } catch (_: Exception) { null }
                    if (bitmap != null) runOnUiThread {
                        if (tag == track.uri.toString()) setImageBitmap(bitmap)
                    }
                }
                setOnClickListener { if (selectionMode) toggleTrackSelection(track) else play(track) }
            }
            row.setOnLongClickListener { toggleTrackSelection(track); true }
            if (selectionMode) row.addView(TextView(this).apply { text = if (track.uri.toString() in selectedForTrash) "☑" else "□"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(0xFFCE55FF.toInt()); setOnClickListener { toggleTrackSelection(track) } }, LinearLayout.LayoutParams(dp(34), dp(56)))
            row.addView(cover, LinearLayout.LayoutParams(dp(56), dp(56)))
            row.addView(TextView(this).apply {
                text = track.title + "\\n" + displayedArtist(track)
                textSize = 14f
                maxLines = 2
                setTextColor(0xFFF4E9FF.toInt())
                setPadding(dp(10), 0, dp(4), 0)
                setOnClickListener { if (selectionMode) toggleTrackSelection(track) else play(track) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = if (track.uri.toString() in favorites) "★" else "☆"
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(if (track.uri.toString() in favorites) 0xFFFFD54F.toInt() else 0xFFCEB9DF.toInt())
                setOnClickListener {
                    val updated = prefs.getStringSet("favorites", emptySet()).orEmpty().toMutableSet()
                    if (!updated.add(track.uri.toString())) updated.remove(track.uri.toString())
                    prefs.edit().putStringSet("favorites", updated).apply()
                    renderTracks()
                }
            }, LinearLayout.LayoutParams(dp(32), dp(56)))
            row.addView(TextView(this).apply {
                text = "ℹ"
                textSize = 21f
                gravity = Gravity.CENTER
                setTextColor(0xFFCE55FF.toInt())
                setOnClickListener { showTrackInfo(track) }
            }, LinearLayout.LayoutParams(dp(30), dp(56)))
            row.addView(TextView(this).apply {
                text="⋮";textSize=23f;gravity=Gravity.CENTER;setTextColor(0xFFCE55FF.toInt())
                setOnClickListener{
                    val options = if (track.folder == "Áudios do WhatsApp")
                        arrayOf("Transferir para minhas músicas", "Editar dados", "Renovar música", "Informações", "Excluir")
                    else arrayOf("Editar dados", "Renovar música", "Definir gênero", "Informações", "Excluir")
                    AlertDialog.Builder(this@MainActivity).setTitle(track.title)
                        .setItems(options) { _, which ->
                            if (track.folder == "Áudios do WhatsApp") {
                                when (which) {
                                    0 -> transferWhatsAppAudio(track)
                                    1 -> editTrackMetadata(track)
                                    2 -> renewTrack(track)
                                    3 -> showTrackInfo(track)
                                    4 -> confirmTrashTracks(track.title, listOf(track.uri))
                                }
                            } else when (which) {
                                0 -> editTrackMetadata(track)
                                1 -> renewTrack(track)
                                2 -> setTrackGenre(track)
                                3 -> showTrackInfo(track)
                                4 -> confirmTrashTracks(track.title, listOf(track.uri))
                            }
                        }.show().apply { window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt())) }
                }
            },LinearLayout.LayoutParams(dp(30),dp(56)))
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    private fun play(track: Track) {
        currentTrack = track
        val counts = JSONObject(prefs.getString("play_counts", "{}") ?: "{}")
        val uriKey = track.uri.toString(); counts.put(uriKey, counts.optInt(uriKey, 0) + 1)
        val history = org.json.JSONArray(prefs.getString("history", "[]") ?: "[]")
        val ordered = mutableListOf<String>()
        ordered.add(track.uri.toString())
        for (i in 0 until history.length()) {
            val value = history.optString(i)
            if (value.isNotBlank() && value != track.uri.toString()) ordered.add(value)
        }
        prefs.edit().putString("history", org.json.JSONArray(ordered.take(100)).toString()).putString("play_counts", counts.toString()).apply()
        nowPlaying.text = "Tocando: ${track.title} — ${track.artist}"
        updateMiniPlayer(track)
        val queue = if (selectedFolder == "Todas as músicas") tracks.toList()
            else visibleTracks.takeIf { it.isNotEmpty() && it.any { item -> item.id == track.id } } ?: tracks
        val index = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        persistAutoQueue(queue, index)
        val intent = android.content.Intent(this, PlaybackService::class.java).apply {
            action = PlaybackService.ACTION_PLAY
            putStringArrayListExtra(PlaybackService.EXTRA_URIS, ArrayList(queue.map { it.uri.toString() }))
            putStringArrayListExtra(PlaybackService.EXTRA_TITLES, ArrayList(queue.map { it.title }))
            putStringArrayListExtra(PlaybackService.EXTRA_ARTISTS, ArrayList(queue.map { it.artist }))
            putExtra(PlaybackService.EXTRA_INDEX, index)
            putExtra(PlaybackService.EXTRA_MODE, playbackMode)
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun playRandomFromCurrentList() {
        val queue = if (selectedFolder == "Todas as músicas") tracks.toList() else visibleTracks.toList()
        if (queue.isEmpty()) {
            Toast.makeText(this, "Esta pasta não tem músicas para reprodução aleatória.", Toast.LENGTH_SHORT).show()
            return
        }
        val chosen = queue.random()
        persistAutoQueue(queue, queue.indexOf(chosen))
        val counts = JSONObject(prefs.getString("play_counts", "{}") ?: "{}")
        val key = chosen.uri.toString()
        counts.put(key, counts.optInt(key, 0) + 1)
        val previous = org.json.JSONArray(prefs.getString("history", "[]") ?: "[]")
        val recent = mutableListOf(key)
        for (i in 0 until previous.length()) previous.optString(i).takeIf { it.isNotBlank() && it != key }?.let { recent.add(it) }
        prefs.edit().putString("play_counts", counts.toString()).putString("history", org.json.JSONArray(recent.take(100)).toString()).apply()
        currentTrack = chosen
        nowPlaying.text = "Tocando aleatoriamente: ${chosen.title} — ${chosen.artist}"
        updateMiniPlayer(chosen)
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = PlaybackService.ACTION_PLAY
            putStringArrayListExtra(PlaybackService.EXTRA_URIS, ArrayList(queue.map { it.uri.toString() }))
            putStringArrayListExtra(PlaybackService.EXTRA_TITLES, ArrayList(queue.map { it.title }))
            putStringArrayListExtra(PlaybackService.EXTRA_ARTISTS, ArrayList(queue.map { it.artist }))
            putExtra(PlaybackService.EXTRA_INDEX, queue.indexOf(chosen))
            putExtra(PlaybackService.EXTRA_MODE, "ALEATÓRIO")
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    private fun persistAutoQueue(queue: List<Track>, selectedIndex: Int) {
        val savedUris = org.json.JSONArray()
        queue.forEach { savedUris.put(it.uri.toString()) }
        prefs.edit()
            .putString("android_auto_queue", savedUris.toString())
            .putInt("android_auto_index", selectedIndex.coerceAtLeast(0))
            .apply()
    }

    private fun togglePlayback() {
        startService(android.content.Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_TOGGLE))
    }

    private fun updateMiniPlayer(track: Track) {
        miniPanel.visibility = android.view.View.VISIBLE
        miniTitle.text = "Tocando: ${track.title}"
        miniArtist.text = track.artist
        pagePlayerTitle?.text = "♫ ${track.title} — ${track.artist}"
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, track.uri)
            val bytes = retriever.embeddedPicture
            if (bytes != null) miniArt.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            else miniArt.setImageResource(android.R.drawable.ic_media_play)
            retriever.release()
        } catch (_: Exception) {
            miniArt.setImageResource(android.R.drawable.ic_media_play)
        }
    }

    private fun showFullScreenPlayer() {
        val track = currentTrack ?: return
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URI, track.uri.toString())
            putExtra(PlayerActivity.EXTRA_TITLE, track.title)
            putExtra(PlayerActivity.EXTRA_ARTIST, track.artist)
        })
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
        super.onDestroy()
    }
}
