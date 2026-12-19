package com.siercorp.samusic

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class CloudActivity : Activity() {
    private val purple = 0xFFCE8BFF.toInt()
    private val textColor = 0xFFF5EDFF.toInt()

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
            text = "Encontre músicas autorizadas e organize sua biblioteca na nuvem."
            textSize = 14f; setTextColor(0xFFD7C7E8.toInt()); setPadding(0, 8, 0, 20)
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(18, 28, 18, 28)
        }
        val icon = TextView(this).apply { text = "☁"; textSize = 64f; setTextColor(purple); gravity = Gravity.CENTER }
        val heading = TextView(this).apply {
            text = "Catálogo autorizado em preparação"; textSize = 18f; setTextColor(textColor)
            gravity = Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, 12, 0, 8)
        }
        val description = TextView(this).apply {
            text = "As músicas aparecerão aqui quando forem disponibilizadas com autorização dos titulares."
            textSize = 14f; setTextColor(0xFFD7C7E8.toInt()); gravity = Gravity.CENTER
        }
        val catalogTab = tab("Catálogo", true)
        val personalTab = tab("Minha nuvem", false)
        catalogTab.setOnClickListener {
            catalogTab.background = rounded(0xFF7440A5.toInt())
            personalTab.background = rounded(0xFF30213F.toInt())
            heading.text = "Catálogo autorizado em preparação"
            description.text = "As músicas aparecerão aqui quando forem disponibilizadas com autorização dos titulares."
        }
        personalTab.setOnClickListener {
            personalTab.background = rounded(0xFF7440A5.toInt())
            catalogTab.background = rounded(0xFF30213F.toInt())
            heading.text = "Sua biblioteca particular"
            description.text = "Suas pastas e músicas sincronizadas ficarão disponíveis somente na sua conta. A sincronização será ativada quando a nuvem estiver conectada."
        }
        tabs.addView(catalogTab, LinearLayout.LayoutParams(0, 48, 1f))
        tabs.addView(personalTab, LinearLayout.LayoutParams(0, 48, 1f))
        content.addView(icon); content.addView(heading); content.addView(description)
        val scroll = ScrollView(this).apply { addView(content) }
        root.addView(header); root.addView(subtitle)
        root.addView(tabs); root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 24f }
    private fun tab(label: String, selected: Boolean) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f; setTextColor(textColor)
        background = rounded(if (selected) 0xFF7440A5.toInt() else 0xFF30213F.toInt())
    }
}
