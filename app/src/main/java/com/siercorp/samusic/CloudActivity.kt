package com.siercorp.samusic

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

class CloudActivity : Activity() {
    private val purple = 0xFFCE8BFF.toInt()
    private val textColor = 0xFFF5EDFF.toInt()
    private val apiUrl = "https://tpnpmfvplkkomzgkzivk.supabase.co"
    private val publishableKey = "sb_publishable_cSzrnPP48nytGtz0DDia-g_s5RFiGOc"
    private lateinit var results: LinearLayout
    private lateinit var search: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 20)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF100D1B.toInt(), 0xFF251638.toInt(), 0xFF321B4B.toInt()))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "☁ NUVEM SAMUSIC"; textSize = 22f; setTextColor(purple)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val back = Button(this).apply {
            text = "Voltar"; isAllCaps = false; setTextColor(textColor)
            background = rounded(0xFF563078.toInt()); setOnClickListener { finish() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(back)
        val subtitle = TextView(this).apply {
            text = "Pesquise músicas liberadas no catálogo SAMUSIC."
            textSize = 14f; setTextColor(0xFFD7C7E8.toInt()); setPadding(0, 8, 0, 12)
        }
        search = EditText(this).apply {
            hint = "Nome da música ou cantor"; setSingleLine(true); textSize = 16f
            setTextColor(textColor); setHintTextColor(0xFFB8A8C8.toInt())
        }
        val searchButton = Button(this).apply {
            text = "Pesquisar"; isAllCaps = false; setTextColor(textColor)
            background = rounded(0xFF7440A5.toInt())
            setOnClickListener { loadTracks(search.text.toString().trim()) }
        }
        status = TextView(this).apply {
            text = "Carregando catálogo..."; textSize = 14f; setTextColor(0xFFD7C7E8.toInt())
            setPadding(0, 14, 0, 12)
        }
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(results) }
        root.addView(header); root.addView(subtitle); root.addView(search)
        root.addView(searchButton); root.addView(status)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        loadTracks("")
    }

    private fun loadTracks(term: String) {
        status.text = "Buscando músicas..."
        results.removeAllViews()
        Thread {
            try {
                val filter = if (term.isBlank()) "is_active=eq.true&select=id,title,artist,album,genre,audio_path&order=title.asc&limit=100"
                    else "is_active=eq.true&select=id,title,artist,album,genre,audio_path&or=(title.ilike.*${URLEncoder.encode(term, "UTF-8")}*,artist.ilike.*${URLEncoder.encode(term, "UTF-8")}*)&order=title.asc&limit=100"
                val conn = (URL("$apiUrl/rest/v1/samusic_tracks?$filter").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 12000; readTimeout = 12000
                    setRequestProperty("apikey", publishableKey)
                    setRequestProperty("Authorization", "Bearer $publishableKey")
                    setRequestProperty("Accept", "application/json")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val data = JSONArray(body)
                runOnUiThread {
                    if (data.length() == 0) status.text = "Nenhuma música disponível ainda. Volte em breve!"
                    else {
                        status.text = "${data.length()} música(s) encontrada(s)"
                        for (i in 0 until data.length()) {
                            val item = data.getJSONObject(i)
                            val title = item.optString("title")
                            val artist = item.optString("artist")
                            val meta = listOf(item.optString("album"), item.optString("genre")).filter { it.isNotBlank() }.joinToString(" • ")
                            val card = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL; setPadding(14, 12, 14, 12)
                                background = rounded(0xFF30213F.toInt())
                            }
                            val name = TextView(this).apply {
                                text = title; textSize = 17f; setTextColor(textColor)
                                typeface = android.graphics.Typeface.DEFAULT_BOLD
                            }
                            val by = TextView(this).apply {
                                text = if (meta.isBlank()) artist else "$artist\n$meta"
                                textSize = 13f; setTextColor(0xFFD7C7E8.toInt())
                            }
                            val download = Button(this).apply {
                                text = "Baixar"; isAllCaps = false; setTextColor(textColor)
                                background = rounded(0xFF7440A5.toInt())
                                setOnClickListener { downloadTrack(item.optString("audio_path")) }
                            }
                            card.addView(name); card.addView(by); card.addView(download)
                            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            lp.bottomMargin = 12; results.addView(card, lp)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Não foi possível conectar agora. Verifique sua internet e tente novamente." }
            }
        }.start()
    }

    private fun downloadTrack(path: String) {
        if (path.isBlank()) return
        val encoded = path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val link = "$apiUrl/storage/v1/object/public/samusic-catalog/$encoded"
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))
            startActivity(intent)
        } catch (_: Exception) {
            status.text = "Não foi possível abrir o arquivo."
        }
    }

    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 24f }
}
