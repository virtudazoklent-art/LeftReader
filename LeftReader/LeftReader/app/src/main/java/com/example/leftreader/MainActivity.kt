package com.example.leftreader

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.*
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MainActivity : Activity() {
    private val CREAM = Color.parseColor("#FAF7F2")
    private val INK = Color.parseColor("#2B2622")
    private val MUTED = Color.parseColor("#8A8178")
    private val ACC = Color.parseColor("#B5532F")
    private val coverColors = listOf("#8C5E58", "#4F6D7A", "#6B705C", "#7A5C8F", "#A5754A", "#3D5A6C")

    class Theme(val bg: String, val fg: String, val bar: Int, val txt: Int)
    private val themes = listOf(
        Theme("#FFFFFF", "#1A1A1A", Color.parseColor("#F3F0EA"), Color.parseColor("#2B2622")),
        Theme("#F4ECD8", "#5B4636", Color.parseColor("#E9DDC0"), Color.parseColor("#5B4636")),
        Theme("#000000", "#E0E0E0", Color.parseColor("#232323"), Color.parseColor("#E8E8E8"))
    )
    private val fontNames = listOf("Original", "Lora", "Nunito", "Noto Sans", "Open Sans", "Arbutus Slab", "Domine", "Lato")
    private val serif = setOf("Lora", "Arbutus Slab", "Domine")

    class Entry(val uri: String, var title: String, var author: String, var cover: String, var ch: Int, var frac: Double, var total: Int,
                var read: Long = 0, var added: Long = 0, var ver: Int = 2)
    class Parsed(val files: Map<String, ByteArray>, val spine: List<String>, val chapters: List<Pair<String, Int>>,
                 val title: String, val author: String, val cover: ByteArray?, val tocSpine: List<Int>)

    inner class MaxScroll(c: Context) : ScrollView(c) {
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w,
            View.MeasureSpec.makeMeasureSpec((resources.displayMetrics.heightPixels * 0.55).toInt(), View.MeasureSpec.AT_MOST))
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private lateinit var libRoot: FrameLayout
    private lateinit var libContent: LinearLayout
    private lateinit var readerRoot: FrameLayout
    private lateinit var web: WebView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var sheet: FrameLayout
    private lateinit var sheetScroll: MaxScroll
    private lateinit var sheetBody: LinearLayout
    private val barTexts = ArrayList<TextView>()

    private val lib = ArrayList<Entry>()
    private var cur: Entry? = null
    @Volatile private var files: Map<String, ByteArray> = emptyMap()
    private var spine = listOf<String>()
    private var chapters = listOf<Pair<String, Int>>()
    private var ch = 0
    private var trackScroll = false
    private var userMoved = false
    private var loadToken = 0
    private val handler = Handler(Looper.getMainLooper())
    private val saver = Runnable { saveNow() }
    private var pendingFrac = 0.0
    private var reading = false
    private var barsOn = true
    private var sheetOpen = false

    private var theme = 0; private var font = 0; private var bold = false; private var italic = false
    private var size = 19; private var lh = 16; private var pad = 16; private var ws = 0; private var ps = -1
    private var sortMode = 0; private var sheetKind = ""; private var fl = true; private var rx = false


    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp(w: Int, h: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, h, wt)
    private fun rounded(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }
    private fun alpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("s", MODE_PRIVATE)
        theme = prefs.getInt("theme", 0); font = prefs.getInt("font", 0)
        bold = prefs.getBoolean("bold", false); italic = prefs.getBoolean("italic", false)
        size = prefs.getInt("size", 19); lh = prefs.getInt("lh", 16); pad = prefs.getInt("pad", 16); ws = prefs.getInt("ws", 0); ps = prefs.getInt("ps", -1); sortMode = prefs.getInt("sort", 0); fl = prefs.getBoolean("fl", true); rx = prefs.getBoolean("rx", false)
        loadLib()
        root = FrameLayout(this)
        buildLibraryShell(); buildReader()
        root.addView(libRoot, -1, -1); root.addView(readerRoot, -1, -1)
        setContentView(root)
        showLibrary()
        intent?.data?.let { importBooks(listOf(it), true) }
    }

    // ---------- library data ----------
    private fun loadLib() {
        lib.clear()
        try {
            val a = JSONArray(prefs.getString("lib", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                lib.add(Entry(o.getString("uri"), o.optString("title"), o.optString("author"), o.optString("cover"),
                    o.optInt("ch"), o.optDouble("frac", 0.0), o.optInt("total", 1), o.optLong("read"), o.optLong("added"), o.optInt("ver", 1)))
            }
        } catch (_: Exception) {}
    }

    private fun saveLib() {
        val a = JSONArray()
        lib.forEach { a.put(JSONObject().put("uri", it.uri).put("title", it.title).put("author", it.author)
            .put("cover", it.cover).put("ch", it.ch).put("frac", it.frac).put("total", it.total).put("read", it.read).put("added", it.added).put("ver", it.ver)) }
        prefs.edit().putString("lib", a.toString()).apply()
    }

    // ---------- library UI ----------
    private fun buildLibraryShell() {
        libRoot = FrameLayout(this).apply { setBackgroundColor(CREAM) }
        libContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        libRoot.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(libContent) }, -1, -1)
        val fab = TextView(this).apply {
            text = "+"; textSize = 32f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ACC) }
            elevation = dp(8).toFloat(); setOnClickListener { pickFiles() }
        }
        libRoot.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(22), dp(26)) })
    }

    private fun buildLibrary() {
        libContent.removeAllViews()
        val p = dp(20)
        libContent.addView(TextView(this).apply {
            text = "Library"; textSize = 34f; setTextColor(INK); setTypeface(Typeface.SERIF, Typeface.BOLD); setPadding(p, dp(26), p, 0)
        })
        libContent.addView(TextView(this).apply {
            text = if (lib.isEmpty()) "" else "${lib.size} book${if (lib.size > 1) "s" else ""}  ·  tap ⋮ to rename or remove"
            textSize = 13f; setTextColor(MUTED); setPadding(p, dp(2), p, dp(6))
        })
        if (lib.isNotEmpty()) {
            val sr = LinearLayout(this).apply { setPadding(p, dp(4), p, dp(4)) }
            listOf("Recently read", "A–Z", "Newly added").forEachIndexed { i, n ->
                sr.addView(TextView(this).apply {
                    text = n; textSize = 13f; setPadding(dp(14), dp(7), dp(14), dp(7))
                    background = rounded(if (i == sortMode) ACC else Color.parseColor("#EFE9DE"), 16)
                    setTextColor(if (i == sortMode) Color.WHITE else INK)
                    setOnClickListener { sortMode = i; prefs.edit().putInt("sort", i).apply(); buildLibrary() }
                }, lp(-2, -2).apply { rightMargin = dp(8) })
            }
            libContent.addView(sr)
        }
        if (lib.isEmpty()) {
            libContent.addView(TextView(this).apply {
                text = "Your shelf is empty.\nTap + to add EPUB files from your phone."
                textSize = 16f; setTextColor(MUTED); gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f); setPadding(p, dp(140), p, 0)
            })
            buildTag()
            return
        }
        val w = resources.displayMetrics.widthPixels
        val cols = (w / dp(170)).coerceIn(2, 6)
        val gap = dp(14)
        val cw = (w - p * 2 - gap * (cols - 1)) / cols
        sortedLib().chunked(cols).forEach { rowBooks ->
            val row = LinearLayout(this).apply { setPadding(p, gap, p, dp(6)) }
            rowBooks.forEachIndexed { i, e -> row.addView(card(e, cw), lp(cw, -2).apply { if (i > 0) leftMargin = gap }) }
            libContent.addView(row)
        }
        buildTag()
        libContent.addView(View(this), lp(1, dp(110)))
    }

    private fun buildTag() = libContent.addView(TextView(this).apply {
        text = "Left Reader  ·  build 7"; textSize = 11f; setTextColor(MUTED); gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0)
    })

    private fun card(e: Entry, cw: Int): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnClickListener { openEntry(e) }
            setOnLongClickListener { bookMenu(e); true }
        }
        val cover = FrameLayout(this).apply {
            background = rounded(Color.parseColor(coverColors[Math.abs(e.title.hashCode()) % coverColors.size]), 10)
            clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND; elevation = dp(3).toFloat()
        }
        val bm = if (e.cover.isNotEmpty()) BitmapFactory.decodeFile(e.cover) else null
        if (bm != null) cover.addView(ImageView(this).apply { setImageBitmap(bm); scaleType = ImageView.ScaleType.CENTER_CROP }, -1, -1)
        else cover.addView(TextView(this).apply {
            text = e.title; setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            setTypeface(Typeface.SERIF, Typeface.BOLD); setPadding(dp(10), dp(10), dp(10), dp(10)); maxLines = 6; ellipsize = android.text.TextUtils.TruncateAt.END
        }, -1, -1)
        cover.addView(TextView(this).apply {
            text = "⋮"; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) }
            setOnClickListener { bookMenu(e) }
        }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        c.addView(cover, lp(cw, cw * 3 / 2))
        c.addView(TextView(this).apply {
            text = e.title; textSize = 14f; setTextColor(INK); setTypeface(typeface, Typeface.BOLD)
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(8), 0, 0)
        })
        if (e.author.isNotBlank()) c.addView(TextView(this).apply {
            text = e.author; textSize = 12f; setTextColor(MUTED); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val pct = (((e.ch + e.frac) / e.total.coerceAtLeast(1)) * 100).toInt().coerceIn(0, 100)
        if (e.ch > 0 || e.frac > 0.01) {
            val bar = FrameLayout(this).apply { background = rounded(Color.parseColor("#E4DED4"), 3) }
            bar.addView(View(this).apply { background = rounded(ACC, 3) }, FrameLayout.LayoutParams((cw * pct / 100).coerceAtLeast(dp(4)), dp(4)))
            c.addView(bar, lp(-1, dp(4)).apply { topMargin = dp(8) })
            c.addView(TextView(this).apply { text = "$pct% read"; textSize = 11f; setTextColor(MUTED); setPadding(0, dp(3), 0, 0) })
        }
        return c
    }

    private fun sortedLib(): List<Entry> = when (sortMode) {
        0 -> lib.sortedWith(compareByDescending<Entry> { it.read }.thenByDescending { it.added })
        1 -> lib.sortedBy { it.title.lowercase() }
        else -> lib.sortedByDescending { it.added }
    }

    private fun removeEntry(e: Entry) {
        lib.remove(e); if (e.cover.isNotEmpty()) File(e.cover).delete(); saveLib(); buildLibrary()
    }

    private fun dlg(): Pair<Dialog, LinearLayout> {
        val d = Dialog(this); d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(Color.WHITE, 20); setPadding(dp(22), dp(20), dp(14), dp(10)) }
        d.setContentView(v)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout((resources.displayMetrics.widthPixels * 0.86).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        return d to v
    }

    private fun dTitle(s: String) = TextView(this).apply {
        text = s; textSize = 17f; setTextColor(INK); setTypeface(Typeface.SERIF, Typeface.BOLD)
        maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, dp(8), dp(6))
    }

    private fun dRow(t: String, c: Int, f: () -> Unit) = TextView(this).apply {
        text = t; textSize = 16f; setTextColor(c); setPadding(0, dp(13), dp(8), dp(13)); setOnClickListener { f() }
    }

    private fun dBtn(t: String, c: Int, f: () -> Unit) = TextView(this).apply {
        text = t; setTextColor(c); textSize = 15f; setTypeface(typeface, Typeface.BOLD); setPadding(dp(14), dp(10), dp(14), dp(10)); setOnClickListener { f() }
    }

    private fun bookMenu(e: Entry) {
        val (d, v) = dlg()
        v.addView(dTitle(e.title))
        v.addView(dRow("Rename", INK) { d.dismiss(); rename(e) })
        v.addView(dRow("Remove from library", ACC) { d.dismiss(); confirm("Remove \"${e.title}\" from your library?") { removeEntry(e) } })
        v.addView(dRow("Cancel", MUTED) { d.dismiss() })
        d.show()
    }

    private fun rename(e: Entry) {
        val (d, v) = dlg()
        v.addView(dTitle("Rename book"))
        val et = EditText(this).apply {
            setText(e.title); setSelectAllOnFocus(true); setSingleLine(true); setTextColor(INK); textSize = 16f
            backgroundTintList = ColorStateList.valueOf(ACC); setPadding(0, dp(10), dp(8), dp(10))
        }
        v.addView(et)
        val r = LinearLayout(this).apply { gravity = Gravity.END; setPadding(0, dp(10), 0, 0) }
        r.addView(dBtn("Cancel", MUTED) { d.dismiss() })
        r.addView(dBtn("Save", ACC) {
            val t = et.text.toString().trim()
            if (t.isNotEmpty()) { e.title = t; saveLib(); buildLibrary() }
            d.dismiss()
        })
        v.addView(r)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show(); et.requestFocus()
    }

    private fun confirm(msg: String, yes: () -> Unit) {
        val (d, v) = dlg()
        v.addView(TextView(this).apply { text = msg; textSize = 16f; setTextColor(INK); setPadding(0, 0, dp(8), dp(12)) })
        val r = LinearLayout(this).apply { gravity = Gravity.END }
        r.addView(dBtn("Cancel", MUTED) { d.dismiss() }); r.addView(dBtn("Remove", ACC) { d.dismiss(); yes() })
        v.addView(r)
        d.show()
    }

    // ---------- importing ----------
    private fun pickFiles() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(i, 1)
    }

    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        if (rc != 1 || res != RESULT_OK || d == null) return
        val us = ArrayList<Uri>()
        d.clipData?.let { for (i in 0 until it.itemCount) us.add(it.getItemAt(i).uri) } ?: d.data?.let { us.add(it) }
        us.forEach { try { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }
        importBooks(us, false)
    }

    private fun importBooks(uris: List<Uri>, openFirst: Boolean) {
        Toast.makeText(this, "Adding books…", Toast.LENGTH_SHORT).show()
        Thread {
            val added = ArrayList<Entry>(); var first: Entry? = null
            for (u in uris) {
                try {
                    val s = u.toString()
                    var e = lib.firstOrNull { it.uri == s }
                    if (e == null) {
                        val p = parse(u)
                        e = Entry(s, p.title, p.author, p.cover?.let { saveCover(it, s) } ?: "", 0, 0.0, p.chapters.size.coerceAtLeast(1), 0, System.currentTimeMillis())
                        added.add(e)
                    }
                    if (first == null) first = e
                } catch (ex: Exception) {
                    runOnUiThread { Toast.makeText(this, "Could not add a book: ${ex.message}", Toast.LENGTH_LONG).show() }
                }
            }
            runOnUiThread {
                lib.addAll(0, added); saveLib()
                if (!reading) buildLibrary()
                if (openFirst) first?.let { openEntry(it) }
            }
        }.start()
    }

    private fun saveCover(b: ByteArray, key: String): String {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, o)
            var s = 1; while (o.outWidth / s > 700) s *= 2
            val bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return ""
            val f = File(filesDir, "c${Math.abs(key.hashCode())}.jpg")
            FileOutputStream(f).use { bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            f.path
        } catch (_: Exception) { "" }
    }

    // ---------- epub parsing ----------
    private fun xml(b: ByteArray) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(b))

    private fun res(dir: String, href: String): String {
        val parts = ArrayList<String>()
        val full = (if (dir.isEmpty()) "" else "$dir/") + URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
        for (s in full.split('/')) when (s) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            else -> parts.add(s)
        }
        return parts.joinToString("/")
    }

    private fun parse(uri: Uri): Parsed {
        val m = HashMap<String, ByteArray>()
        contentResolver.openInputStream(uri)!!.use { ins ->
            ZipInputStream(ins).use { z ->
                var e = z.nextEntry
                while (e != null) { if (!e.isDirectory) m[e.name] = z.readBytes(); e = z.nextEntry }
            }
        }
        val opfPath = (xml(m["META-INF/container.xml"]!!).getElementsByTagName("rootfile").item(0) as Element).getAttribute("full-path")
        val dir = opfPath.substringBeforeLast('/', "")
        val opf = xml(m[opfPath]!!)
        val manifest = HashMap<String, Element>()
        val items = opf.getElementsByTagName("item")
        for (i in 0 until items.length) { val e = items.item(i) as Element; manifest[e.getAttribute("id")] = e }
        val refs = opf.getElementsByTagName("itemref")
        val sp = ArrayList<String>()
        for (i in 0 until refs.length) {
            val e = manifest[(refs.item(i) as Element).getAttribute("idref")] ?: continue
            sp.add(res(dir, e.getAttribute("href")))
        }
        val tl = ArrayList<Pair<String, Int>>()
        fun add(t: String, href: String, base: String) {
            val k = sp.indexOf(res(base, href.substringBefore('#')))
            if (k >= 0 && t.isNotBlank()) tl.add(t.trim() to k)
        }
        val nav = manifest.values.firstOrNull { it.getAttribute("properties").contains("nav") }
        val ncx = manifest.values.firstOrNull { it.getAttribute("media-type") == "application/x-dtbncx+xml" }
        if (nav != null) {
            val np = res(dir, nav.getAttribute("href")); val base = np.substringBeforeLast('/', "")
            Regex("<a[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
                .findAll(String(m[np]!!)).forEach { add(android.text.Html.fromHtml(it.groupValues[2].replace(Regex("<[^>]*>"), ""), 0).toString(), it.groupValues[1], base) }
        } else if (ncx != null) {
            val np = res(dir, ncx.getAttribute("href")); val base = np.substringBeforeLast('/', "")
            val pts = xml(m[np]!!).getElementsByTagName("navPoint")
            for (i in 0 until pts.length) {
                val p = pts.item(i) as Element
                add(p.getElementsByTagName("text").item(0).textContent,
                    (p.getElementsByTagName("content").item(0) as Element).getAttribute("src"), base)
            }
        }
        var cover: String? = null
        val metas = opf.getElementsByTagName("meta")
        for (i in 0 until metas.length) {
            val e = metas.item(i) as Element
            if (e.getAttribute("name") == "cover") cover = manifest[e.getAttribute("content")]?.getAttribute("href")
        }
        if (cover == null) cover = manifest.values.firstOrNull { it.getAttribute("properties").contains("cover-image") }?.getAttribute("href")
        if (cover == null) cover = manifest.values.firstOrNull { it.getAttribute("media-type").startsWith("image") && it.getAttribute("id").contains("cover", true) }?.getAttribute("href")
        val title = opf.getElementsByTagName("dc:title").item(0)?.textContent?.trim() ?: "Untitled"
        val author = opf.getElementsByTagName("dc:creator").item(0)?.textContent?.trim() ?: ""
        // Like LNReader: every item in the book's reading order is a chapter, the table of contents only supplies names.
        // A file with no TOC name is called "<previous name> (2)", "(3)"...; the very first one falls back to its file name.
        val labels = HashMap<Int, String>(); tl.forEach { labels[it.second] = it.first }
        var prevName = ""; var part = 2
        val chs = sp.indices.map { k ->
            var name = labels[k] ?: ""
            if (name.isEmpty()) {
                if (prevName.isEmpty()) name = sp[k].substringAfterLast('/').substringBeforeLast('.')
                else { name = "$prevName ($part)"; part++ }
            } else { prevName = name; part = 2 }
            name to k
        }
        val seen = HashSet<Int>()
        val oldToc = tl.filter { seen.add(it.second) }.map { it.second }  // old table-of-contents order, for migrating saved positions
        return Parsed(m, sp, chs, title, author, cover?.let { m[res(dir, it)] }, oldToc)
    }

    // ---------- reader UI ----------
    private fun buildReader() {
        readerRoot = FrameLayout(this)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.allowFileAccess = false
        web.settings.setSupportZoom(false); web.isHorizontalScrollBarEnabled = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (r.url.host != "epub.local") return null
                val path = r.url.path?.trimStart('/') ?: return null
                val data = files[path] ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, ByteArrayInputStream(ByteArray(0)))
                val mime = when (path.substringAfterLast('.', "").lowercase()) {
                    "xhtml", "html", "htm", "xml" -> "text/html"
                    "css" -> "text/css"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
                    "gif" -> "image/gif"; "svg" -> "image/svg+xml"; "webp" -> "image/webp"
                    "ttf" -> "font/ttf"; "otf" -> "font/otf"; "woff" -> "font/woff"; "woff2" -> "font/woff2"
                    else -> "application/octet-stream"
                }
                return WebResourceResponse(mime, "utf-8", ByteArrayInputStream(data))
            }
            override fun onPageFinished(v: WebView, url: String?) { inject() }
        }
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (sheetOpen) { closeSheet(); return false }
                if (e.x > web.width * 0.3 && e.x < web.width * 0.7) setBars(!barsOn)
                return false
            }
        })
        web.setOnTouchListener { _, e ->
            gd.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_MOVE) { userMoved = true; trackScroll = true }
            false
        }
        web.setOnScrollChangeListener { _, _, _, _, _ ->
            if (trackScroll) { handler.removeCallbacks(saver); handler.postDelayed(saver, 400) }
        }
        readerRoot.addView(web, -1, -1)

        fun btn(t: String, click: () -> Unit) = TextView(this).apply {
            text = t; textSize = 14f; gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD)
            setOnClickListener { click() }; barTexts.add(this)
        }
        topBar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; elevation = dp(8).toFloat() }
        topBar.addView(btn("‹") { leaveReader() }.apply { textSize = 30f }, lp(dp(52), dp(52)))
        titleView = TextView(this).apply { textSize = 15f; setSingleLine(); setTypeface(Typeface.SERIF, Typeface.BOLD); setPadding(0, 0, dp(16), 0) }
        barTexts.add(titleView)
        topBar.addView(titleView, lp(0, dp(52), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        readerRoot.addView(topBar, FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP).apply { setMargins(dp(10), dp(10), dp(10), 0) })

        bottomBar = LinearLayout(this).apply { elevation = dp(8).toFloat() }
        bottomBar.addView(btn("Prev") { prev() }, lp(0, dp(54), 1f))
        bottomBar.addView(btn("Contents") { if (sheetOpen && sheetKind == "toc") closeSheet() else showToc() }, lp(0, dp(54), 1f))
        bottomBar.addView(btn("Aa") { if (sheetOpen && sheetKind == "set") closeSheet() else showSettings() }.apply { textSize = 18f }, lp(0, dp(54), 1f))
        bottomBar.addView(btn("Next") { next() }, lp(0, dp(54), 1f))
        readerRoot.addView(bottomBar, FrameLayout.LayoutParams(-1, dp(54), Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(14)) })

        sheet = FrameLayout(this).apply { visibility = View.GONE; elevation = dp(12).toFloat() }
        sheetScroll = MaxScroll(this).apply { isVerticalScrollBarEnabled = false }
        sheetBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(16)) }
        sheetScroll.addView(sheetBody); sheet.addView(sheetScroll, -1, -2)
        readerRoot.addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(10), 0, dp(10), dp(80)) })
    }

    private fun applyTheme() {
        val t = themes[theme]
        topBar.background = rounded(t.bar, 26); bottomBar.background = rounded(t.bar, 26); sheet.background = rounded(t.bar, 24)
        barTexts.forEach { it.setTextColor(t.txt) }
        readerRoot.setBackgroundColor(Color.parseColor(t.bg)); web.setBackgroundColor(Color.parseColor(t.bg))
        sysBars()
    }

    private fun sysBars() {
        val d = window.decorView
        if (!reading) {
            window.statusBarColor = CREAM; window.navigationBarColor = CREAM
            d.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or (if (Build.VERSION.SDK_INT >= 26) 0x10 else 0)
        } else if (!barsOn) {
            d.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        } else {
            val c = Color.parseColor(themes[theme].bg); val light = theme != 2
            window.statusBarColor = c; window.navigationBarColor = c
            d.systemUiVisibility = (if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0) or (if (light && Build.VERSION.SDK_INT >= 26) 0x10 else 0)
        }
    }

    private fun setBars(show: Boolean) {
        barsOn = show
        val v = if (show) View.VISIBLE else View.GONE
        topBar.visibility = v; bottomBar.visibility = v
        if (!show) closeSheet()
        sysBars()
    }

    private fun openSheet() { sheetOpen = true; sheet.visibility = View.VISIBLE; sheetScroll.scrollTo(0, 0) }
    private fun closeSheet() { sheetOpen = false; sheet.visibility = View.GONE }

    private fun showLibrary() {
        reading = false; closeSheet()
        readerRoot.visibility = View.GONE; libRoot.visibility = View.VISIBLE
        web.loadUrl("about:blank")
        buildLibrary(); sysBars()
    }

    private fun openEntry(e: Entry) {
        cur = e; spine = emptyList(); chapters = emptyList(); trackScroll = false
        reading = true; barsOn = true
        libRoot.visibility = View.GONE; readerRoot.visibility = View.VISIBLE
        topBar.visibility = View.VISIBLE; bottomBar.visibility = View.VISIBLE; closeSheet()
        titleView.text = e.title; applyTheme()
        Thread {
            try {
                val p = parse(Uri.parse(e.uri))
                runOnUiThread {
                    files = p.files; spine = p.spine; chapters = p.chapters; e.total = p.chapters.size.coerceAtLeast(1)
                    if (e.ver < 2) { e.ch = p.tocSpine.getOrElse(e.ch) { 0 }; e.ver = 2 }
                    ch = e.ch.coerceIn(0, p.chapters.size - 1); pendingFrac = e.frac
                    e.read = System.currentTimeMillis(); saveLib()
                    loadChapter()
                }
            } catch (ex: Exception) {
                runOnUiThread { Toast.makeText(this, "Could not open book: ${ex.message}", Toast.LENGTH_LONG).show(); showLibrary() }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun saveNow() {
        val e = cur ?: return
        if (!reading || chapters.isEmpty()) return
        handler.removeCallbacks(saver)
        val h = (web.contentHeight * web.scale - web.height).coerceAtLeast(1f)
        e.ch = ch; e.read = System.currentTimeMillis()
        if (trackScroll) e.frac = (web.scrollY / h).toDouble().coerceIn(0.0, 1.0)
        saveLib()
    }

    private fun leaveReader() { saveNow(); showLibrary() }

    override fun onPause() { super.onPause(); if (reading) saveNow() }

    override fun onBackPressed() {
        when { sheetOpen -> closeSheet(); reading -> leaveReader(); else -> super.onBackPressed() }
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); if (!reading) buildLibrary() }

    private fun loadChapter() {
        if (chapters.isEmpty()) return
        trackScroll = false; userMoved = false; loadToken++
        cur?.let { it.ch = ch; it.frac = pendingFrac; saveLib() }
        val sp = spine[chapters[ch].second]
        web.loadUrl("https://epub.local/" + sp.split('/').joinToString("/") { Uri.encode(it) })
    }

    // Next / Prev follow the book's reading order, one file at a time, exactly like LNReader
    private fun next() { if (ch < chapters.size - 1) { ch++; pendingFrac = 0.0; loadChapter() } }
    private fun prev() { if (ch > 0) { ch--; pendingFrac = 0.0; loadChapter() } }

    // Layout-carrying tags (never img/svg) whose margins, padding, floats and offsets are flattened by "Force left align"
    private val flatTags = "p,div,span,section,article,aside,header,footer,main,nav,blockquote,center,figure,figcaption," +
        "ul,ol,li,dl,dt,dd,table,h1,h2,h3,h4,h5,h6,i,em,b,strong,a,font,small,big,u,s,sub,sup,cite,q,pre,code,label,details,summary"

    // Always on: nothing may be wider than the screen, long unbreakable strings (e.g. pasted links) wrap instead of forcing a sideways swipe
    private val fitCss =
        "html{overflow-x:hidden !important}" +
        "html,body{width:auto !important;max-width:100% !important;min-width:0 !important;overflow-x:hidden !important}" +
        "body *{max-width:100% !important;min-width:0 !important;box-sizing:border-box !important;" +
        "overflow-wrap:anywhere !important;word-break:break-word !important}" +
        "pre{white-space:pre-wrap !important}" +
        "table{width:auto !important}"

    private val leftCss =
        "body *{text-align:left !important;text-align-last:left !important;text-indent:0 !important}" +
        "${flatTags}{margin-left:0 !important;padding-left:0 !important;float:none !important;left:auto !important;" +
        "right:auto !important;transform:none !important;translate:none !important;" +
        "justify-content:flex-start !important;justify-items:start !important;align-items:flex-start !important}" +
        "ul,ol{list-style-position:inside !important}" +
        "span:empty,i:empty,b:empty,em:empty,strong:empty,a:empty,font:empty,u:empty{display:none !important}" +
        "::first-letter{margin-left:0 !important;padding-left:0 !important}"

    private fun css(): String {
        val t = themes[theme]
        val fam = if (font == 0) "" else { val n = fontNames[font]; "font-family:'$n',${if (n in serif) "serif" else "sans-serif"} !important;" }
        val w = if (bold) "font-weight:700 !important;" else ""
        val it = if (italic) "font-style:italic !important;" else ""
        return "html,body{background:${t.bg} !important;margin:0 !important}" +
            "body{padding:48px ${pad}px 72px ${pad}px !important;box-sizing:border-box !important;max-width:100% !important}" +
            fitCss +
            "body,body *{color:${t.fg} !important;" +
            "line-height:${lh / 10.0} !important;word-spacing:${ws * 5 / 100.0}em !important;background-color:transparent !important;$fam$w$it}" +
            (if (fl) leftCss else "") +
            "p,div,span,li,td,blockquote{font-size:${size}px !important}" +
            (if (ps >= 0) "p{margin-top:0 !important;margin-bottom:${ps / 10.0}em !important}" else "") +
            "::first-letter{float:none !important;font-size:inherit !important}" +
            "img,svg{max-width:100% !important;height:auto !important}"
    }

    private fun inject() {
        if (!reading || spine.isEmpty()) return
        val js = """(function(){
          if(!document.getElementById('rsf')){var l=document.createElement('link');l.id='rsf';l.rel='stylesheet';
          l.href='https://fonts.googleapis.com/css2?family=Lora&family=Nunito&family=Noto+Sans&family=Open+Sans&family=Arbutus+Slab&family=Domine&family=Lato&display=swap';document.head.appendChild(l);}
          var s=document.getElementById('rs');if(!s){s=document.createElement('style');s.id='rs';document.head.appendChild(s);}
          s.textContent=${JSONObject.quote(css())};
          document.querySelectorAll('meta[name=viewport]').forEach(function(m){m.remove();});
          var mv=document.createElement('meta');mv.name='viewport';mv.content='width=device-width,initial-scale=1';document.head.appendChild(mv);
          document.querySelectorAll('body *').forEach(function(e){var ws=getComputedStyle(e).whiteSpace;
            if(ws==='nowrap')e.style.setProperty('white-space','normal','important');
            else if(ws==='pre')e.style.setProperty('white-space','pre-wrap','important');});
          if(${rx}){
            var BL=/^[\s\u00a0\u200b-\u200d\u2060\ufeff]*${'$'}/;
            var END=/[\s\u00a0\u200b-\u200d\u2060\ufeff]+${'$'}/;
            var BLK=/^(P|DIV|LI|BLOCKQUOTE|H[1-6]|UL|OL|TABLE|HR|FIGURE|SECTION|ARTICLE|PRE|DL)${'$'}/;
            var sig=function(n,fwd){n=fwd?n.nextSibling:n.previousSibling;
              while(n&&n.nodeType===3&&BL.test(n.nodeValue))n=fwd?n.nextSibling:n.previousSibling;return n;};
            document.querySelectorAll('p,div').forEach(function(e){
              if(BL.test(e.textContent)&&!e.querySelector('img,svg,hr,video,audio,canvas,table,object,iframe,math'))e.remove();
            });
            document.querySelectorAll('p,div,li,h1,h2,h3,h4,h5,h6,blockquote').forEach(function(e){
              var w=document.createTreeWalker(e,4),last=null,n;
              while((n=w.nextNode()))if(!BL.test(n.nodeValue))last=n;
              if(last)last.nodeValue=last.nodeValue.replace(END,'');
            });
            for(var pass=0;pass<8;pass++){var chg=false;
              document.querySelectorAll('br').forEach(function(b){
                if(!b.parentNode)return;
                var pv=sig(b,false),nx=sig(b,true);
                var edge=BLK.test(b.parentNode.nodeName)&&(!pv||!nx);
                var near=(pv&&pv.nodeType===1&&BLK.test(pv.nodeName))||(nx&&nx.nodeType===1&&BLK.test(nx.nodeName));
                var pp=pv&&pv.nodeName==='BR'?sig(pv,false):null;
                if(edge||near||(pp&&pp.nodeName==='BR')){b.remove();chg=true;}
              });
              if(!chg)break;}
          }
          if(${fl}){
            var RE=/^[\s\u00ad\u034f\u061c\u115f\u1160\u17b4\u17b5\u180e\u200b-\u200f\u202a-\u202f\u205f-\u2064\u2800\u3000\u3164\ufeff\uffa0]+/;
            var lead=function(root){var w=document.createTreeWalker(root,4),n=w.nextNode();
              while(n){var v=n.nodeValue.replace(RE,'');if(v!==n.nodeValue)n.nodeValue=v;if(v.length)return true;n=w.nextNode();}return false;};
            document.querySelectorAll('p,div,h1,h2,h3,h4,h5,h6,li,blockquote,pre,td,th,dt,dd,figcaption,section,article,center,summary').forEach(function(e){lead(e);});
            document.querySelectorAll('br').forEach(function(b){
              var n=b.nextSibling;
              while(n){
                if(n.nodeType===3){var v=n.nodeValue.replace(RE,'');n.nodeValue=v;if(v.length)break;}
                else if(n.nodeType===1){if(/^(BR|IMG|SVG|HR|TABLE)${'$'}/i.test(n.tagName))break;if(lead(n))break;}
                n=n.nextSibling;
              }
            });
            document.querySelectorAll('[align]').forEach(function(e){e.removeAttribute('align');});
          }
        })();"""
        web.evaluateJavascript(js, null)
        val f = pendingFrac; pendingFrac = 0.0; val tok = loadToken
        if (f > 0) {
            val go = Runnable {
                if (tok == loadToken && !userMoved)
                    web.evaluateJavascript("window.scrollTo(0,$f*Math.max(0,document.documentElement.scrollHeight-window.innerHeight))", null)
            }
            web.postDelayed(go, 350)
            web.postDelayed({ go.run(); if (tok == loadToken) trackScroll = true }, 1100)
        } else trackScroll = true
    }

    // Reload the current chapter but come back to the same spot (needed when "Force left align" is switched off,
    // because the script edits the page text and only a fresh load restores the original)
    @Suppress("DEPRECATION")
    private fun reloadKeepingPlace() {
        if (chapters.isEmpty()) return
        val h = (web.contentHeight * web.scale - web.height).coerceAtLeast(1f)
        pendingFrac = (web.scrollY / h).toDouble().coerceIn(0.0, 1.0)
        loadChapter()
    }

    private fun changed() {
        prefs.edit().putInt("theme", theme).putInt("font", font).putBoolean("bold", bold).putBoolean("italic", italic)
            .putInt("size", size).putInt("lh", lh).putInt("pad", pad).putInt("ws", ws).putInt("ps", ps).putBoolean("fl", fl).putBoolean("rx", rx).apply()
        applyTheme(); inject()
    }

    // ---------- sheets ----------
    private fun heading(s: String) = TextView(this).apply {
        val t = themes[theme]
        text = s.uppercase(); textSize = 11f; letterSpacing = 0.12f; setTextColor(alpha(t.txt, 150)); setPadding(0, dp(16), 0, dp(8))
    }

    private fun showToc() {
        val t = themes[theme]
        sheetBody.removeAllViews()
        sheetBody.addView(heading("Contents"))
        chapters.forEachIndexed { n, (name, _) ->
            sheetBody.addView(TextView(this).apply {
                text = name; textSize = 16f; setPadding(0, dp(11), 0, dp(11))
                setTextColor(if (n == ch) ACC else t.txt); if (n == ch) setTypeface(typeface, Typeface.BOLD)
                setOnClickListener { pendingFrac = 0.0; ch = n; closeSheet(); loadChapter() }
            })
        }
        sheetKind = "toc"; openSheet()
    }

    private fun styleChip(v: TextView, on: Boolean) {
        v.background = rounded(if (on) ACC else alpha(themes[theme].txt, 30), 18)
        v.setTextColor(if (on) Color.WHITE else themes[theme].txt)
    }

    private fun chip(text: String) = TextView(this).apply { this.text = text; textSize = 14f; setPadding(dp(16), dp(9), dp(16), dp(9)) }

    private fun chipRow(names: List<String>, sel: Int, pick: (Int) -> Unit): View {
        val row = LinearLayout(this); val views = ArrayList<TextView>()
        names.forEachIndexed { i, n ->
            val v = chip(n).apply { setOnClickListener { pick(i); views.forEachIndexed { j, x -> styleChip(x, j == i) } } }
            views.add(v); row.addView(v, lp(-2, -2).apply { rightMargin = dp(8) })
        }
        views.forEachIndexed { j, x -> styleChip(x, j == sel) }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun toggle(label: String, on: Boolean, style: Int, set: (Boolean) -> Unit): View {
        var state = on
        return chip(label).apply {
            setTypeface(Typeface.DEFAULT, style); styleChip(this, state)
            setOnClickListener { state = !state; set(state); styleChip(this, state) }
        }
    }

    private fun seek(name: String, min: Int, max: Int, cur: Int, fmt: (Int) -> String, set: (Int) -> Unit) {
        val t = themes[theme]
        val head = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        val v = TextView(this).apply { text = fmt(cur); textSize = 13f; setTextColor(alpha(t.txt, 170)) }
        head.addView(TextView(this).apply { text = name; textSize = 15f; setTextColor(t.txt) }, lp(0, -2, 1f))
        head.addView(v)
        sheetBody.addView(head)
        sheetBody.addView(SeekBar(this).apply {
            this.max = max - min; progress = cur - min
            progressTintList = ColorStateList.valueOf(ACC); thumbTintList = ColorStateList.valueOf(ACC)
            progressBackgroundTintList = ColorStateList.valueOf(alpha(t.txt, 50))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { v.text = fmt(p + min); if (u) { set(p + min); changed() } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
    }

    private fun showSettings() {
        sheetBody.removeAllViews()
        sheetBody.addView(heading("Background"))
        val sw = LinearLayout(this)
        themes.forEachIndexed { i, th ->
            sw.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor(th.bg))
                    setStroke(dp(if (i == theme) 3 else 1), if (i == theme) ACC else Color.parseColor("#B8B0A4"))
                }
                setOnClickListener { theme = i; changed(); showSettings() }
            }, lp(dp(46), dp(46)).apply { rightMargin = dp(14) })
        }
        sheetBody.addView(sw)
        sheetBody.addView(heading("Font"))
        sheetBody.addView(chipRow(fontNames, font) { font = it; changed() })
        sheetBody.addView(heading("Style"))
        val st = LinearLayout(this)
        st.addView(toggle("Bold", bold, Typeface.BOLD) { bold = it; changed() }, lp(-2, -2).apply { rightMargin = dp(8) })
        st.addView(toggle("Italic", italic, Typeface.ITALIC) { italic = it; changed() })
        sheetBody.addView(st)
        sheetBody.addView(heading("Alignment"))
        val al = LinearLayout(this)
        al.addView(toggle("Force left align", fl, Typeface.BOLD) { fl = it; changed(); reloadKeepingPlace() }, lp(-2, -2).apply { rightMargin = dp(8) })
        al.addView(toggle("Remove extra spacing", rx, Typeface.BOLD) { rx = it; changed(); reloadKeepingPlace() })
        sheetBody.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(al) })
        sheetBody.addView(heading("Layout"))
        seek("Font size", 12, 40, size, { "$it" }) { size = it }
        seek("Line height", 10, 30, lh, { "%.1f".format(it / 10.0) }) { lh = it }
        seek("Paragraph spacing", -1, 30, ps, { if (it < 0) "Original" else "%.1f em".format(it / 10.0) }) { ps = it }
        seek("Word spacing", -8, 12, ws, { "%.2f em".format(it * 0.05) }) { ws = it }
        seek("Side padding", 0, 80, pad, { "$it" }) { pad = it }
        sheetKind = "set"; openSheet()
    }
}
