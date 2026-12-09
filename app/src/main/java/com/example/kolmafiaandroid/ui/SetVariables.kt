package com.example.kolmafiaandroid.ui

import android.content.Context
import net.sourceforge.kolmafia.KolEngine
import org.json.JSONObject
import java.io.File

/**
 * The variables each account changed with the `set` command, so they can be modified or deleted (back to their default)
 * from the Console's Variables tab. KoLmafia itself does not remember which values came from `set`.
 */
object SetVariables {
    data class Entry(val name: String, val value: String, val at: Long)

    private fun file(ctx: Context) = File(ctx.filesDir, "kolmafia/kolmob/set-variables.json")

    private fun account(user: String) = user.trim().lowercase().ifEmpty { "(not logged in)" }

    @Synchronized private fun load(ctx: Context): JSONObject =
        try { file(ctx).takeIf { it.exists() }?.let { JSONObject(it.readText()) } ?: JSONObject() } catch (_: Exception) { JSONObject() }

    @Synchronized private fun save(ctx: Context, all: JSONObject) {
        val f = file(ctx)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(all.toString(1))
        tmp.renameTo(f)
    }

    /** The `name=value` pairs a console line sets: `set a=1`, also several at once as `set a=1; set b=2`. */
    fun parse(line: String): List<Pair<String, String>> =
        splitOutsideQuotes(line).mapNotNull { part ->
            val m = Regex("^\\s*set\\s+([^=\\s][^=]*?)\\s*=(.*)$", RegexOption.IGNORE_CASE).find(part) ?: return@mapNotNull null
            var v = m.groupValues[2].trim()
            if (v.startsWith("\"")) v = v.substring(1, if (v.endsWith("\"") && v.length > 1) v.length - 1 else v.length)
            m.groupValues[1].trim() to v
        }

    private fun splitOutsideQuotes(line: String): List<String> {
        val parts = mutableListOf<String>()
        var quoted = false
        var start = 0
        for ((i, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted
            else if (c == ';' && !quoted) { parts += line.substring(start, i); start = i + 1 }
        }
        parts += line.substring(start)
        return parts
    }

    /** Lists every variable a console line sets. */
    @Synchronized fun recordCommand(ctx: Context, user: String, line: String) {
        val sets = parse(line)
        if (sets.isEmpty()) return
        val all = load(ctx)
        val acct = all.optJSONObject(account(user)) ?: JSONObject().also { all.put(account(user), it) }
        for ((name, value) in sets) {
            acct.put(name, JSONObject().put("value", value).put("at", System.currentTimeMillis()))
        }
        save(ctx, all)
    }

    @Synchronized fun list(ctx: Context, user: String): List<Entry> {
        val acct = load(ctx).optJSONObject(account(user)) ?: return emptyList()
        return acct.keys().asSequence().map { n ->
            val e = acct.getJSONObject(n)
            Entry(n, e.optString("value"), e.optLong("at"))
        }.sortedBy { it.name.lowercase() }.toList()
    }

    @Synchronized fun forget(ctx: Context, user: String, name: String) {
        val all = load(ctx)
        all.optJSONObject(account(user))?.remove(name)
        save(ctx, all)
    }

    /** The live value, its default and whether it is stored, as KolEngine.property gives them; null if the engine fails. */
    fun current(name: String): JSONObject? = try { JSONObject(KolEngine.property(name)) } catch (_: Throwable) { null }
}
