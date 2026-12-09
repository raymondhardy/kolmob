package com.example.kolmafiaandroid.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.text.Spannable
import android.text.method.ArrowKeyMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.view.MotionEvent
import android.widget.TextView
import com.example.kolmafiaandroid.MainActivity

/** Links in KoLmafia's output and in chat: KoL pages open in the Game tab, other websites in the browser. */
object GameLinks {

    /** False for links that lead nowhere (javascript:, mailto:, a bare KoL host). */
    fun canOpen(url: String): Boolean {
        val uri = parse(url)
        return !isGame(uri) || (uri.scheme in listOf(null, "http", "https") && !uri.path.isNullOrBlank())
    }

    fun open(context: Context, url: String) {
        if (!canOpen(url)) return
        val uri = parse(url)
        if (isGame(uri)) {
            val path = uri.path!!.removePrefix("/") + (uri.encodedQuery?.let { "?$it" } ?: "")
            activity(context)?.openGamePage(path)
        } else try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {}
    }

    // KoL breaks up long chat words with invisible zero-width characters, links included
    private fun parse(url: String) = Uri.parse(url.replace(Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\s]"), ""))

    // only the game itself (or a relative link such as KoLmafia's "main.php") opens in the Game tab;
    // the wiki, forums and other kingdomofloathing.com sites are web pages
    private fun isGame(uri: Uri): Boolean {
        val host = uri.host?.lowercase()
        return host == null || host == "kingdomofloathing.com" || host == "www.kingdomofloathing.com" || host == "127.0.0.1" || host == "localhost"
    }

    private fun activity(context: Context): MainActivity? {
        var c: Context? = context
        while (c is ContextWrapper) { if (c is MainActivity) return c; c = c.baseContext }
        return null
    }

    /**
     * For selectable text: a selectable TextView ignores taps on links, so a tap (not a long press that selects)
     * on a link opens it here; everything else still selects and copies as before.
     */
    object SelectableTaps : ArrowKeyMovementMethod() {
        override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP && !widget.hasSelection()) {
                val layout = widget.layout
                if (layout != null) {
                    val x = event.x - widget.totalPaddingLeft + widget.scrollX
                    val y = event.y.toInt() - widget.totalPaddingTop + widget.scrollY
                    val line = layout.getLineForVertical(y)
                    if (x >= layout.getLineLeft(line) && x <= layout.getLineRight(line)) {
                        val off = layout.getOffsetForHorizontal(line, x)
                        val span = buffer.getSpans(off, off, ClickableSpan::class.java).firstOrNull()
                        if (span is URLSpan) { open(widget.context, span.url); return true }
                        if (span != null) { span.onClick(widget); return true }
                    }
                }
            }
            return super.onTouchEvent(widget, buffer, event)
        }
    }
}
