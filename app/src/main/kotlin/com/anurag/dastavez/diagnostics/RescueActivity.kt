package com.anurag.dastavez.diagnostics

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.anurag.dastavez.DastavezApp
import com.anurag.dastavez.MainActivity

/**
 * Opens instead of the app after it failed to start twice in a row. It uses only basic Android views and none of the
 * app's database, model or screens, so whatever is broken there cannot break this too. It shows no papers.
 */
class RescueActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as DastavezApp
        val report = try { app.guard.report() } catch (e: Exception) { e.stackTraceToString() }
        val space = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(space, space, space, space)
            addView(paragraph("Dastavez could not start", 22f, bold = true))
            addView(paragraph("Your papers are still saved. Do not uninstall the app or clear its data. Copy the report below to find out what went wrong.", 15f))
            addView(button("Copy report") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dastavez report", report))
                Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show()
            })
            addView(button("Try again without the smart model") {
                getSharedPreferences("model-use", Context.MODE_PRIVATE).edit().putBoolean("on", false).commit()
                openApp(app)
            })
            addView(button("Try again") { openApp(app) })
            addView(paragraph(report, 12f).apply { setTextIsSelectable(true) })
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
    }

    private fun openApp(app: DastavezApp) {
        app.guard.leaveRescue()
        app.startNormally()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun paragraph(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        setText(value)
        textSize = size
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, (14 * resources.displayMetrics.density).toInt())
    }

    private fun button(label: String, action: (View) -> Unit) = Button(this).apply {
        setText(label)
        isAllCaps = false
        setOnClickListener(action)
    }
}
