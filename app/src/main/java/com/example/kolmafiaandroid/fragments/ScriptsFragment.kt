package com.example.kolmafiaandroid.fragments

import com.example.kolmafiaandroid.ui.rowIcon
import com.example.kolmafiaandroid.ui.listRow
import com.example.kolmafiaandroid.ui.pick
import com.example.kolmafiaandroid.ui.FullScreenDialog
import com.example.kolmafiaandroid.ui.label
import com.example.kolmafiaandroid.ui.dp
import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.example.kolmafiaandroid.KolEngineHost
import com.example.kolmafiaandroid.R
import com.example.kolmafiaandroid.ui.KC
import com.example.kolmafiaandroid.ui.ScriptFiles
import com.example.kolmafiaandroid.ui.SetVariables
import com.example.kolmafiaandroid.ui.ScrollSafeDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * The script manager, as a file manager: your scripts folder with its subfolders, the installed Git and SVN
 * projects pinned at the top, and everything you do with scripts (run, edit, rename, delete, create, import,
 * install and update projects) in one place.
 */
class ScriptsFragment : FullScreenDialog() {

    private val scriptsDir by lazy { File(requireContext().filesDir, "kolmafia/scripts") }
    private val relayDir by lazy { File(requireContext().filesDir, "kolmafia/relay") }
    private var dir: File? = null
    private var sortRecent = false
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var titleView: TextView
    private lateinit var backBtn: TextView
    private var embedded = false
    private lateinit var crumb: TextView
    private lateinit var backCallback: OnBackPressedCallback
    private val busy = mutableSetOf<String>()
    private var installing = false
    private var showProjects = false
    private var showVariables = false
    /** The Variables tab of the Console: this pane shows only the variables set with `set`. */
    private val variablesTab get() = arguments?.getString("view") == "variables"

    private data class Project(
        val name: String, val isGit: Boolean, val branch: String, val commit: String, val revision: Int,
        val scope: String = "global", val owner: String = ""
    )


    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        // as a dialog, Back goes up a folder (or out of Projects) before it closes the manager
        dialog.setOnKeyListener { _, code, ev ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && ev.action == android.view.KeyEvent.ACTION_UP && !variablesTab && (showProjects || (dir ?: scriptsDir) != scriptsDir)) { goUp(); true } else false
        }
        return dialog
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        scriptsDir.mkdirs()
        dir = scriptsDir
        showVariables = variablesTab
        val page = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(KC.page) }

        embedded = !showsDialog
        val fg = if (embedded) KC.text else KC.onAccent
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), if (embedded) 0 else dp(8), dp(8), if (embedded) 0 else dp(8))
            if (!embedded) setBackgroundColor(KC.bar)
        }
        fun headBtn(text: String, size: Float, click: () -> Unit) = TextView(ctx).apply {
            this.text = text; textSize = size; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(6), dp(14), dp(6)); setOnClickListener { click() }
        }
        backBtn = headBtn("‹", if (embedded) 26f else 30f) { goUp() }
        head.addView(backBtn)
        titleView = TextView(ctx).apply {
            textSize = if (embedded) 14f else 19f
            setTextColor(if (embedded) KC.muted else KC.onAccent)
            if (!embedded) typeface = Typeface.DEFAULT_BOLD
            if (embedded) setPadding(dp(8), 0, 0, 0)
        }
        head.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(headBtn("＋", 22f) { if (showVariables) variableDialog(null) else showAddMenu() })
        if (!variablesTab) head.addView(headBtn("⋮", 22f) { showMoreMenu() })
        page.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (embedded) 48 else 56)))

        crumb = TextView(ctx).apply { textSize = 12f; setTextColor(KC.muted); setPadding(dp(16), dp(10), dp(16), dp(4)) }
        if (!embedded) page.addView(crumb)
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), dp(96)) }
        scroll = ScrollView(ctx).apply { addView(list) }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        backCallback = object : OnBackPressedCallback(false) { override fun handleOnBackPressed() { goUp() } }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

        render()
        when (arguments?.getString("action")) {
            "new" -> page.post { newScriptDialog() }
            "install" -> page.post { addProjectDialog() }
            "import" -> page.post { importDialog() }
        }
        return page
    }

    override fun onStart() {
        super.onStart()
        if (showsDialog) (activity as? com.example.kolmafiaandroid.MainActivity)?.fitDialogAboveNav(requireDialog())
    }

    private fun goUp() {
        val d = dir ?: return
        if (showProjects) { showProjects = false; render() }
        else if (d != scriptsDir) { dir = d.parentFile ?: scriptsDir; render() }
        else if (showsDialog) dismiss()
        else (parentFragment as? com.example.kolmafiaandroid.ConsoleFragment)?.showConsoleTab()
    }

    // ---------------------------------------------------------------- listing

    private fun section(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(14), dp(8), dp(4)) }
        row.addView(label(title.uppercase(), 12f, KC.accent, true).apply { letterSpacing = 0.1f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (action != null) row.addView(label(action, 13f, KC.accent, true).apply { setPadding(dp(8), dp(4), dp(8), dp(4)); setOnClickListener { onAction?.invoke() } })
        list.addView(row)
    }

    private fun row(kind: String, tint: Int, name: String, detail: String, boldName: Boolean, onTap: () -> Unit, onLong: (() -> Unit)? = null): LinearLayout {
        val r = listRow(requireContext(), name, detail, rowIcon(requireContext(), kind, tint), boldName, KC.text, onTap, onLong)
        list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return r
    }

    private fun size(b: Long): String = when {
        b >= 1_048_576 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
        b >= 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        else -> "$b B"
    }

    private fun render() {
        val d = dir ?: scriptsDir
        val atRoot = d == scriptsDir
        backCallback.isEnabled = !variablesTab && (!atRoot || showProjects)
        val rel = d.relativeTo(scriptsDir).path.replace(File.separatorChar, '/')
        crumb.text = if (showProjects) "/Projects" else if (showVariables) "/Variables" else if (atRoot) "/" else "/$rel"
        // embedded under the Console | Scripts tabs there is nothing to go back to at the top level, and the path is the title
        titleView.text = if (embedded) crumb.text else if (showProjects) "Projects" else if (showVariables) "Variables" else if (atRoot) "Scripts" else d.name
        backBtn.visibility = if (variablesTab || (embedded && atRoot && !showProjects)) View.GONE else View.VISIBLE
        if (embedded && backBtn.visibility == View.GONE) titleView.setPadding(dp(16), 0, 0, 0) else if (embedded) titleView.setPadding(dp(8), 0, 0, 0)
        list.removeAllViews()
        val y = scroll.scrollY

        if (showVariables) { renderVariables(); return }
        if (showProjects) {
            val projects = scanProjects()
            section("INSTALLED FROM GIT AND SVN", if (projects.size > 1) "Update all" else null) { updateAll(projects) }
            if (installing) row("…", KC.muted, "Installing…", "This can take a minute", false, {})
            if (projects.isEmpty() && !installing) list.addView(label("Nothing installed yet. Use ＋ then Add a project.", 14f, KC.muted).apply { setPadding(dp(12), dp(16), dp(12), dp(16)) })
            for (p in projects) projectRow(p)
            return
        }
        if (atRoot) {
            val projects = scanProjects()
            if (projects.isNotEmpty() || installing) {
                val working = projects.count { it.name in busy } + (if (installing) 1 else 0)
                row("project", KC.accent, "Projects",
                    (if (working > 0) "$working working · " else "") + "${projects.size} installed from Git and SVN", true,
                    { showProjects = true; render(); scroll.scrollTo(0, 0) })
            }
        }

        val hidden = Regex("^\\.git$|^\\.svn$|^\\.kolmob-.*|.*\\.updating$")
        val cmp: Comparator<File> = if (sortRecent) compareByDescending { it.lastModified() } else compareBy { it.name.lowercase(Locale.ROOT) }
        val kids = (d.listFiles() ?: emptyArray()).filter { !hidden.matches(it.name) }
        val folders = kids.filter { it.isDirectory }.sortedWith(cmp)
        val files = kids.filter { it.isFile }.sortedWith(cmp)
        if (atRoot && (installing || scanProjects().isNotEmpty())) section("FILES", if (sortRecent) "Newest first" else "A–Z") { sortRecent = !sortRecent; render() }
        if (kids.isEmpty()) list.addView(label("Empty folder", 14f, KC.muted).apply { setPadding(dp(12), dp(16), dp(12), dp(16)) })
        val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
        for (f in folders) {
            val n = f.listFiles()?.count { !hidden.matches(it.name) } ?: 0
            row("folder", KC.accent, f.name, if (n == 1) "1 item" else "$n items", true, { dir = f; render(); scroll.scrollTo(0, 0) }, { itemMenu(f) })
        }
        val listed = ScriptFiles.list(scriptsDir).toSet()
        for (f in files) {
            val r = ScriptFiles.relName(scriptsDir, f)
            val mark = if (f !in listed) "" else if (ScriptFiles.isHidden(requireContext(), r)) " · hidden from the script list"
                else if (ScriptFiles.isFavourite(requireContext(), r)) " · ★ favourite" else ""
            row(if (f.extension.isEmpty()) "file" else "ext:" + f.extension, KC.muted, f.name, size(f.length()) + " · " + fmt.format(Date(f.lastModified())) + mark, false, { itemMenu(f) }, { itemMenu(f) })
        }
        if (atRoot) {
            val relay = (relayDir.listFiles() ?: emptyArray()).filter {
                it.name.startsWith("relay_") && it.name.lowercase(Locale.ROOT).endsWith(".ash") && !com.example.kolmafiaandroid.ui.GuideBundle.isBundled(it.name)
            }.sortedBy { it.name }
            if (relay.isNotEmpty()) {
                section("RELAY SCRIPTS")
                for (f in relay) row("file", KC.muted, f.name, "Opens in the Game tab", false, {
                    (activity as? com.example.kolmafiaandroid.MainActivity)?.openGamePage(f.name)
                })
            }
        }
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------------------------------------------------------------- files and folders

    private fun runnable(f: File) = f.isFile && f.extension.lowercase(Locale.ROOT) in setOf("ash", "js", "txt")
    private fun editable(f: File) = f.isFile && f.length() <= 1_000_000L &&
        (f.extension.lowercase(Locale.ROOT) in setOf("ash", "js", "txt", "json", "md", "ccs", "xml", "css", "html", "htm", "csv", "properties", "yml", "yaml", "ts", "cfg", "ini", "tsv", "mood") || f.extension.isEmpty())

    private fun itemMenu(f: File) {
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        if (runnable(f)) { labels.add("Run"); acts.add { runScript(f) } }
        if (editable(f)) { labels.add("Edit"); acts.add { ScriptEditorFragment.newInstance(f).show(parentFragmentManager, "script_editor") } }
        if (f.isDirectory) { labels.add("Open"); acts.add { dir = f; render() } }
        if (f in ScriptFiles.list(scriptsDir)) {
            val ctx = requireContext()
            val r = ScriptFiles.relName(scriptsDir, f)
            val fav = ScriptFiles.isFavourite(ctx, r)
            val hid = ScriptFiles.isHidden(ctx, r)
            labels.add(if (fav) "Remove from favourites" else "Add to favourites (top of the script list)")
            acts.add { ScriptFiles.setFavourite(ctx, r, !fav); if (!fav) ScriptFiles.setHidden(ctx, r, false); render() }
            labels.add(if (hid) "Show in the script list" else "Hide from the script list (stays here)")
            acts.add { ScriptFiles.setHidden(ctx, r, !hid); if (!hid) ScriptFiles.setFavourite(ctx, r, false); render() }
        }
        labels.add("Rename"); acts.add { renameDialog(f) }
        labels.add("Delete"); acts.add { deleteDialog(f) }
        ScrollSafeDialogBuilder(requireContext()).setTitle(f.name)
            .setItems(labels.toTypedArray()) { _, which -> acts[which]() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun runScript(f: File) {
        val rel = ScriptFiles.relName(scriptsDir, f)
        com.example.kolmafiaandroid.tools.ScriptRunSheet.run(requireActivity(), rel, "call $rel")
    }

    private fun nameDialog(title: String, hint: String, initial: String, ok: String, onName: (String) -> Unit) {
        val input = EditText(requireContext()).apply {
            this.hint = hint; setText(initial); inputType = InputType.TYPE_CLASS_TEXT; setSingleLine()
            setTextColor(KC.text); setHintTextColor(KC.hint)
            setSelection(0, initial.substringBeforeLast('.', initial).length)
        }
        val box = FrameLayout(requireContext()).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        ScrollSafeDialogBuilder(requireContext()).setTitle(title).setView(box)
            .setPositiveButton(ok) { _, _ ->
                val n = input.text.toString().trim()
                if (n.isEmpty() || n.contains('/') || n.contains('\\') || n == "." || n == "..") {
                    Toast.makeText(requireContext(), "That name won't work", Toast.LENGTH_SHORT).show()
                } else onName(n)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun newScriptDialog() = nameDialog("New script", "name.ash", "", "Create") { n ->
        val name = if (n.contains('.')) n else "$n.ash"
        val f = File(dir ?: scriptsDir, name)
        if (f.exists()) { Toast.makeText(requireContext(), "That name is already used", Toast.LENGTH_SHORT).show(); return@nameDialog }
        try {
            FileOutputStream(f).use { it.write("void main() {\n  print(\"Hello from Kolmob\");\n}\n".toByteArray()) }
            render()
            ScriptEditorFragment.newInstance(f).show(parentFragmentManager, "script_editor")
        } catch (e: Exception) { Toast.makeText(requireContext(), "Could not create it: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    private fun newFolderDialog() = nameDialog("New folder", "folder name", "", "Create") { n ->
        val f = File(dir ?: scriptsDir, n)
        if (f.exists()) Toast.makeText(requireContext(), "That name is already used", Toast.LENGTH_SHORT).show()
        else if (f.mkdirs()) render() else Toast.makeText(requireContext(), "Could not create the folder", Toast.LENGTH_SHORT).show()
    }

    private fun renameDialog(f: File) = nameDialog("Rename", "new name", f.name, "Rename") { n ->
        val target = File(f.parentFile, n)
        if (target.exists()) Toast.makeText(requireContext(), "That name is already used", Toast.LENGTH_SHORT).show()
        else if (f.renameTo(target)) render() else Toast.makeText(requireContext(), "Could not rename it", Toast.LENGTH_SHORT).show()
    }

    private fun deleteDialog(f: File) {
        val n = if (f.isDirectory) (f.walkTopDown().count { it.isFile }) else 0
        ScrollSafeDialogBuilder(requireContext()).setTitle("Delete ${f.name}?")
            .setMessage(if (f.isDirectory) "This folder and the $n file${if (n == 1) "" else "s"} inside it will be removed. This cannot be undone." else "This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                if (!ok) Toast.makeText(requireContext(), "Could not delete it", Toast.LENGTH_SHORT).show()
                render()
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------------------------------------------------------------- menus, import

    // ---------------------------------------------------------------- variables set with `set`

    private val varUser get() = KolEngineHost.currentUser

    private fun shown(v: String) = if (v.isEmpty()) "(empty)" else if (v.length > 80) v.take(80) + "…" else v

    private fun renderVariables() {
        section("SET WITH THE SET COMMAND", "＋ Add") { variableDialog(null) }
        val entries = SetVariables.list(requireContext(), varUser)
        if (entries.isEmpty()) {
            list.addView(label("Nothing yet. Type set name=value in the Console, or tap ＋ Add.", 14f, KC.muted).apply { setPadding(dp(12), dp(16), dp(12), dp(16)) })
        }
        val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
        for (e in entries) {
            val cur = SetVariables.current(e.name)
            val live = cur?.optString("value")
            val lines = mutableListOf("= ${shown(live ?: e.value)}")
            if (live != null && live != e.value) lines += "You set ${shown(e.value)}; something has changed it since"
            lines += (if (cur?.optBoolean("hasDefault") == true) "Default: ${shown(cur.optString("default"))}" else "No default (a script's own variable)") +
                " · set " + fmt.format(Date(e.at))
            row("=", KC.accent, e.name, lines.joinToString("\n"), true, { variableMenu(e) }, { variableMenu(e) })
        }
        renderFoundVariables(entries.map { it.name }.toSet())
    }

    private val openGroups = mutableSetOf<String>()

    /**
     * Stored settings KoLmafia has no default for, so you or a script set them, including ones set before this list
     * existed. Grouped by prefix (auto_, …) because a script such as autoscend keeps hundreds of its own.
     */
    private fun renderFoundVariables(listed: Set<String>) {
        val found = try {
            val arr = JSONArray(net.sourceforge.kolmafia.KolEngine.customProperties())
            (0 until arr.length()).map { arr.getJSONObject(it) }.map { it.getString("name") to it.getString("value") }.filter { it.first !in listed }
        } catch (_: Exception) { emptyList() }
        if (found.isEmpty()) return
        section("FOUND IN YOUR SETTINGS")
        list.addView(label("No KoLmafia default, so you or a script set these. Scripts keep their own state here too: only change what you know.", 12f, KC.muted).apply { setPadding(dp(12), 0, dp(12), dp(6)) })
        fun prefix(n: String): String { val i = n.indexOf('_', 1); return if (i > 0) n.substring(0, i + 1) else "" }
        val groups = found.groupBy { prefix(it.first) }.toSortedMap(compareBy({ it.isEmpty() }, { it.lowercase(Locale.ROOT) }))
        for ((p, vars) in groups) {
            val open = p.isEmpty() || vars.size < 3 || p in openGroups
            if (p.isNotEmpty() && vars.size >= 3) {
                row(if (open) "▾" else "▸", KC.accent, "$p…", "${vars.size} settings", true, {
                    if (!openGroups.remove(p)) openGroups += p
                    render()
                })
            }
            if (!open) continue
            for ((name, value) in vars) {
                val e = SetVariables.Entry(name, value, 0L)
                row("·", KC.muted, name, "= " + shown(value), false, { variableMenu(e) }, { variableMenu(e) })
            }
        }
    }

    private fun variableMenu(e: SetVariables.Entry) {
        val cur = SetVariables.current(e.name)
        val delete = if (cur?.optBoolean("hasDefault") == true) "Delete (back to the default, ${shown(cur.optString("default"))})"
            else "Delete (remove the variable; it has no default)"
        ScrollSafeDialogBuilder(requireContext()).setTitle(e.name)
            .setItems(arrayOf("Modify", delete)) { _, which -> if (which == 0) variableDialog(e) else deleteVariable(e) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun setCommand(name: String, value: String) =
        "set $name=" + if (value.contains(';') || value != value.trim()) "\"$value\"" else value

    /** Puts the variable back to KoLmafia's default, or removes it when it has none, and stops listing it. */
    private fun deleteVariable(e: SetVariables.Entry) {
        val ctx = requireContext().applicationContext
        val user = varUser
        Thread({
            try { net.sourceforge.kolmafia.KolEngine.resetProperty(e.name) } catch (_: Throwable) {}
            SetVariables.forget(ctx, user, e.name)
            activity?.runOnUiThread {
                if (isAdded) render()
                Toast.makeText(ctx, "${e.name} deleted", Toast.LENGTH_SHORT).show()
            }
        }, "kol-unset").start()
    }

    /** Adds a variable (e == null) or modifies one; either way it runs `set` and is listed. */
    private fun variableDialog(e: SetVariables.Entry?) {
        val ctx = requireContext()
        val nameEdit = EditText(ctx).apply { hint = "name, e.g. auto_MLSafetyLimit"; setTextColor(KC.text); setHintTextColor(KC.hint); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        val valueEdit = EditText(ctx).apply { hint = "value"; setTextColor(KC.text); setHintTextColor(KC.hint); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; setSelectAllOnFocus(true) }
        if (e != null) valueEdit.setText(SetVariables.current(e.name)?.optString("value") ?: e.value)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            if (e == null) addView(nameEdit)
            addView(valueEdit)
        }
        ScrollSafeDialogBuilder(ctx).setTitle(e?.name ?: "Add a variable").setView(box)
            .setPositiveButton(if (e == null) "Add" else "Save") { _, _ ->
                val name = e?.name ?: nameEdit.text.toString().trim()
                if (name.isEmpty() || name.contains('=') || name.contains(' ')) {
                    Toast.makeText(ctx, "Enter a name without spaces or =", Toast.LENGTH_SHORT).show(); return@setPositiveButton
                }
                val cmd = setCommand(name, valueEdit.text.toString())
                SetVariables.recordCommand(ctx, varUser, cmd)
                KolEngineHost.execute(cmd) { activity?.runOnUiThread { if (isAdded) render() } }
            }.setNegativeButton("Cancel", null).show()
        if (e != null) valueEdit.requestFocus()
    }

    private fun showAddMenu() {
        val items = arrayOf("New script", "New folder", "Import a script from a link", "Add a project from GitHub or SVN")
        ScrollSafeDialogBuilder(requireContext()).setTitle("Add")
            .setItems(items) { _, which ->
                when (which) { 0 -> newScriptDialog(); 1 -> newFolderDialog(); 2 -> importDialog(); else -> addProjectDialog() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showMoreMenu() {
        val items = arrayOf(if (sortRecent) "Sort A–Z" else "Sort newest first", "Update all projects")
        ScrollSafeDialogBuilder(requireContext()).setTitle("Scripts")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> { sortRecent = !sortRecent; render() }
                    else -> updateAll(scanProjects())
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun importDialog() {
        val input = EditText(requireContext()).apply {
            hint = "https://…/script.ash"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine()
            setTextColor(KC.text); setHintTextColor(KC.hint)
        }
        val box = FrameLayout(requireContext()).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        ScrollSafeDialogBuilder(requireContext()).setTitle("Import a script").setView(box)
            .setPositiveButton("Import") { _, _ ->
                val u = input.text.toString().trim()
                if (!u.startsWith("https://")) Toast.makeText(requireContext(), "Use a link that starts with https://", Toast.LENGTH_SHORT).show()
                else downloadScript(rawFileUrl(u))
            }.setNegativeButton("Cancel", null).show()
    }

    /** A file's GitHub page (…/blob/branch/file.ash) shows the page, not the script: fetch the raw file instead. */
    private fun rawFileUrl(u: String): String =
        Regex("^https://github\\.com/([^/]+)/([^/]+)/(?:blob|raw)/(.+)$").find(u)
            ?.let { m -> "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}" } ?: u

    private fun downloadScript(urlString: String) {
        val into = dir ?: scriptsDir
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val c = URL(urlString).openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 30000; c.instanceFollowRedirects = true
                if (c.responseCode != HttpURLConnection.HTTP_OK) throw Exception("HTTP ${c.responseCode}")
                if (c.contentType?.startsWith("text/html") == true) throw Exception("that link is a web page, not a script file")
                val fileName = urlString.substringAfterLast("/").substringBefore('?').takeIf {
                    it.endsWith(".ash") || it.endsWith(".txt") || it.endsWith(".js")
                } ?: throw Exception("the link must end with .ash, .js or .txt")
                c.inputStream.use { ins -> FileOutputStream(File(into, fileName)).use { ins.copyTo(it) } }
                withContext(Dispatchers.Main) { if (isAdded) { render(); Toast.makeText(requireContext(), "Imported $fileName", Toast.LENGTH_SHORT).show() } }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { if (isAdded) Toast.makeText(requireContext(), "Import failed: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    // ---------------------------------------------------------------- projects

    private fun scanProjects(): List<Project> {
        val out = ArrayList<Project>()
        val base = File(requireContext().filesDir, "kolmafia")
        File(base, "git").listFiles()?.forEach { d ->
            if (d.isDirectory && !d.name.endsWith(".updating")) {
                var branch = "unknown"; var commit = "unknown"
                try {
                    val j = JSONObject(File(d, ".kolmob-git.json").readText())
                    branch = j.optString("branch", "unknown"); commit = j.optString("commit", "unknown").take(7)
                } catch (_: Exception) {}
                out.add(Project(d.name, true, branch, commit, 0))
            }
        }
        File(base, "svn").listFiles()?.forEach { d ->
            if (d.isDirectory && !d.name.endsWith(".updating")) {
                var rev = 0
                try { rev = JSONObject(File(d, ".kolmob-svn.json").readText()).optInt("revision", 0) } catch (_: Exception) {}
                out.add(Project(d.name, false, "", "", rev))
            }
        }
        out.sortBy { it.name.lowercase(Locale.ROOT) }
        val scopes = try { File(base, "kolmob/projects.json").let { if (it.exists()) JSONObject(it.readText()) else JSONObject() } } catch (_: Exception) { JSONObject() }
        return out.map { p ->
            val e = scopes.optJSONObject((if (p.isGit) "git/" else "svn/") + p.name)
            if (e != null) p.copy(scope = e.optString("scope", "global"), owner = e.optString("owner", "")) else p
        }
    }

    private fun projectRow(p: Project) {
        val kind = if (p.isGit) "Git · ${p.branch} · ${p.commit}" else "SVN · revision ${p.revision}"
        val who = if (p.scope == "user") "only ${p.owner}" else "everyone"
        val state = if (p.name in busy) "Working…" else "$kind · $who"
        row("project", if (p.isGit) KC.accent else KC.warn, p.name, state, true, { if (p.name !in busy) projectMenu(p) }, { if (p.name !in busy) projectMenu(p) })
    }

    private fun projectMenu(p: Project) {
        val labels = ArrayList<String>(); val acts = ArrayList<() -> Unit>()
        labels.add("Update"); acts.add { runProject(p, if (p.isGit) "git update ${p.name}" else "svn update ${p.name}", "Updated ${p.name}") }
        if (p.isGit) { labels.add("Change branch"); acts.add { changeBranch(p) } }
        labels.add("Who gets it"); acts.add { changeScope(p) }
        labels.add("View source files"); acts.add {
            com.example.kolmafiaandroid.ui.FileBrowser.show(requireActivity(), File(requireContext().filesDir, "kolmafia/" + (if (p.isGit) "git/" else "svn/") + p.name), p.name, scriptsDir) { render() }
        }
        labels.add("Remove project"); acts.add {
            ScrollSafeDialogBuilder(requireContext()).setTitle("Remove ${p.name}?")
                .setMessage("Its scripts will be removed from your scripts folder too.")
                .setPositiveButton("Remove") { _, _ -> runProject(p, if (p.isGit) "git delete ${p.name}" else "svn delete ${p.name}", "Removed ${p.name}") }
                .setNegativeButton("Cancel", null).show()
        }
        ScrollSafeDialogBuilder(requireContext()).setTitle(p.name)
            .setItems(labels.toTypedArray()) { _, which -> acts[which]() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun runProject(p: Project, command: String, done: String) {
        busy.add(p.name); render()
        KolEngineHost.execute(command) {
            activity?.runOnUiThread {
                busy.remove(p.name)
                if (isAdded) { render(); Toast.makeText(requireContext(), done, Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun updateAll(projects: List<Project>) {
        if (projects.isEmpty()) { Toast.makeText(requireContext(), "No projects installed", Toast.LENGTH_SHORT).show(); return }
        projects.forEach { busy.add(it.name) }
        render()
        fun next(i: Int) {
            if (i >= projects.size) {
                activity?.runOnUiThread { busy.clear(); if (isAdded) { render(); Toast.makeText(requireContext(), "All projects updated", Toast.LENGTH_SHORT).show() } }
                return
            }
            val p = projects[i]
            KolEngineHost.execute(if (p.isGit) "git update ${p.name}" else "svn update ${p.name}") { next(i + 1) }
        }
        next(0)
    }

    private fun changeScope(p: Project) {
        val who = KolEngineHost.currentUser.ifEmpty { "this account" }
        pick("Who gets ${p.name}?", listOf("Everyone (all accounts)", "Only $who"), selected = if (p.scope == "user") 1 else 0) { which ->
            KolEngineHost.setProjectScope((if (p.isGit) "git/" else "svn/") + p.name, if (which == 1) "user" else "global") {
                activity?.runOnUiThread { if (isAdded) render() }
            }
        }
    }

    /** Branches of a GitHub repository (default branch first), or null when they can't be fetched. */
    private fun fetchBranches(repoUrl: String, done: (List<String>?) -> Unit) {
        val m = Regex("github\\.com/([^/]+)/([^/]+)").find(repoUrl)
        if (m == null) { done(null); return }
        val api = "https://api.github.com/repos/${m.groupValues[1]}/${m.groupValues[2]}"
        Thread {
            val result: List<String>? = try {
                fun get(u: String): String {
                    val c = URL(u).openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 10000
                    c.setRequestProperty("Accept", "application/vnd.github+json")
                    return c.inputStream.bufferedReader().use { it.readText() }
                }
                val def = JSONObject(get(api)).optString("default_branch", "")
                val arr = JSONArray(get("$api/branches?per_page=100"))
                val names = (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }.toMutableList()
                if (def.isNotEmpty()) { names.remove(def); names.add(0, def) }
                names
            } catch (e: Exception) { null }
            activity?.runOnUiThread { done(result) }
        }.start()
    }

    /** Drop-down of branches with [selected] (or the default) preselected; falls back to typing when the list can't be fetched. */
    private fun pickBranch(title: String, repoUrl: String, selected: String?, onPick: (String) -> Unit) {
        fetchBranches(repoUrl) { names ->
            if (!isAdded) return@fetchBranches
            if (names.isNullOrEmpty()) {
                val input = EditText(requireContext()).apply { setText(selected ?: ""); hint = "branch"; setSingleLine(); setTextColor(KC.text); setHintTextColor(KC.hint) }
                val box = FrameLayout(requireContext()).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
                ScrollSafeDialogBuilder(requireContext()).setTitle(title)
                    .setMessage("Couldn't load the branch list; type one.").setView(box)
                    .setPositiveButton("OK") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onPick) }
                    .setNegativeButton("Cancel", null).show()
                return@fetchBranches
            }
            val items = if (selected != null && selected !in names) listOf(selected) + names else names
            val idx = items.indexOf(selected ?: names[0]).coerceAtLeast(0)
            val labels = items.mapIndexed { i, n -> if (selected == null && i == 0) "$n (default)" else n }
            pick(title, labels, selected = idx) { which -> onPick(items[which]) }
        }
    }

    private fun changeBranch(p: Project) {
        val meta = File(requireContext().filesDir, "kolmafia/git/${p.name}/.kolmob-git.json")
        val url = try { JSONObject(meta.readText()).optString("url", "") } catch (_: Exception) { "" }
        if (url.isEmpty()) { Toast.makeText(requireContext(), "Can't find this project's repository link", Toast.LENGTH_LONG).show(); return }
        pickBranch("Branch for ${p.name}", url, p.branch) { branch ->
            if (branch == p.branch) return@pickBranch
            busy.add(p.name); render()
            val wasUser = p.scope == "user"
            KolEngineHost.execute("git delete ${p.name}") {
                KolEngineHost.execute("git checkout $url $branch") {
                    val finish = {
                        activity?.runOnUiThread {
                            busy.remove(p.name)
                            if (isAdded) {
                                render()
                                val ok = scanProjects().any { it.isGit && it.branch == branch && it.name.endsWith("-$branch") }
                                Toast.makeText(requireContext(), if (ok) "Switched to $branch" else "Switch failed - see the Console log", Toast.LENGTH_LONG).show()
                            }
                        }
                        Unit
                    }
                    if (wasUser) {
                        val newId = "git/" + p.name.removeSuffix("-" + p.branch) + "-" + branch
                        KolEngineHost.setProjectScope(newId, "user") { finish() }
                    } else finish()
                }
            }
        }
    }

    private fun addProjectDialog() {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val input = EditText(ctx).apply {
            hint = "https://github.com/user/repo"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine()
            setTextColor(KC.text); setHintTextColor(KC.hint)
        }
        box.addView(input)
        val who = KolEngineHost.currentUser.ifEmpty { "this account" }
        val scopeBox = CheckBox(ctx).apply { text = "Only for $who (other accounts will not get these scripts)"; setTextColor(KC.soft) }
        box.addView(scopeBox)
        box.addView(label("Popular", 12f, KC.accent, true).apply { setPadding(0, dp(12), 0, dp(2)) })
        fun popular(name: String, url: String, desc: String) {
            box.addView(label(name, 15f, KC.text, true).apply { setPadding(0, dp(8), 0, 0); setOnClickListener { input.setText(url) } })
            box.addView(label(desc, 12f, KC.muted).apply { setOnClickListener { input.setText(url) } })
        }
        popular("autoscend", "https://github.com/loathers/autoscend", "Automates ascension runs")
        popular("zlib", "https://svn.code.sf.net/p/zlib/code", "A shared library many scripts need")
        ScrollSafeDialogBuilder(ctx).setTitle("Add a project").setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton("Install") { _, _ ->
                val url = input.text.toString().trim()
                val isGit = net.sourceforge.kolmafia.KolEngine.gitCheckoutArgs(url) != null
                val isSvn = url.contains("svn.")
                if (url.isEmpty() || (!isGit && !isSvn)) {
                    Toast.makeText(ctx, "That is not a Git or SVN link", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val scope = if (scopeBox.isChecked) "user" else "global"
                val args = net.sourceforge.kolmafia.KolEngine.gitCheckoutArgs(url)
                if (isGit && args != null && !args.contains(" ")) {
                    pickBranch("Which branch?", args, null) { branch -> install("$args $branch", scope) }
                } else install(url, scope)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun install(url: String, scope: String) {
        installing = true; showProjects = true; render()
        KolEngineHost.installProject(url, scope) {
            activity?.runOnUiThread {
                installing = false
                if (isAdded) { render(); Toast.makeText(requireContext(), "Installed", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    companion object {
        /** The pane for the Console's Variables tab. */
        fun variables() = ScriptsFragment().apply { arguments = Bundle().apply { putString("view", "variables") } }
    }
}
