package com.example.leftreader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class MainActivity : Activity() {
    class Theme(val bg: String, val fg: String, val bar: Int, val barText: Int)
    private val themes = listOf(
        Theme("#FFFFFF", "#1A1A1A", Color.parseColor("#F2F2F2"), Color.BLACK),
        Theme("#F4ECD8", "#5B4636", Color.parseColor("#E8DDC2"), Color.parseColor("#5B4636")),
        Theme("#000000", "#E0E0E0", Color.parseColor("#1C1C1C"), Color.WHITE)
    )
    private val fontNames = listOf("Original", "Lora", "Nunito", "Noto Sans", "Open Sans", "Arbutus Slab", "Domine", "Lato")
    private val serif = setOf("Lora", "Arbutus Slab", "Domine")

    private lateinit var prefs: SharedPreferences
    private lateinit var web: WebView
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var titleView: TextView
    private val buttons = ArrayList<TextView>()

    @Volatile private var files: Map<String, ByteArray> = emptyMap()
    private var spine = listOf<String>()
    private var toc = listOf<Pair<String, Int>>()
    private var idx = 0
    private var barsOn = true

    // settings
    private var theme = 0; private var font = 0; private var bold = false; private var italic = false
    private var size = 19; private var lh = 16; private var pad = 16

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("s", MODE_PRIVATE)
        theme = prefs.getInt("theme", 0); font = prefs.getInt("font", 0)
        bold = prefs.getBoolean("bold", false); italic = prefs.getBoolean("italic", false)
        size = prefs.getInt("size", 19); lh = prefs.getInt("lh", 16); pad = prefs.getInt("pad", 16)

        val root = FrameLayout(this)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (r.url.host != "epub.local") return null
                val path = r.url.path?.trimStart('/') ?: return null
                val data = files[path] ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, ByteArrayInputStream(ByteArray(0)))
                val ext = path.substringAfterLast('.', "").lowercase()
                val mime = when (ext) {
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
                val w = web.width
                if (e.x > w * 0.3 && e.x < w * 0.7) toggleBars()
                return false
            }
        })
        web.setOnTouchListener { _, e -> gd.onTouchEvent(e); false }
        root.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        titleView = TextView(this).apply { textSize = 16f; setSingleLine(); setPadding(dp(16), 0, dp(8), 0) }
        top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; alpha = 0.97f }
        top.addView(titleView, LinearLayout.LayoutParams(0, dp(52), 1f))
        top.addView(barButton("Open") { pickFile() }, LinearLayout.LayoutParams(dp(80), dp(52)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        bottom = LinearLayout(this).apply { alpha = 0.97f }
        bottom.addView(barButton("◀ Prev") { prev() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        bottom.addView(barButton("☰ TOC") { showToc() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        bottom.addView(barButton("⚙") { showSettings() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        bottom.addView(barButton("Next ▶") { next() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
        applyBars()

        val uri = intent?.data ?: prefs.getString("uri", null)?.let { Uri.parse(it) }
        if (uri != null) openBook(uri, intent?.data == null) else showWelcome()
    }

    private fun barButton(t: String, click: () -> Unit) = TextView(this).apply {
        text = t; textSize = 15f; gravity = Gravity.CENTER; setOnClickListener { click() }; buttons.add(this)
    }

    private fun applyBars() {
        val t = themes[theme]
        top.setBackgroundColor(t.bar); bottom.setBackgroundColor(t.bar)
        titleView.setTextColor(t.barText); buttons.forEach { it.setTextColor(t.barText) }
        web.setBackgroundColor(Color.parseColor(t.bg))
    }

    private fun toggleBars() {
        barsOn = !barsOn
        val v = if (barsOn) View.VISIBLE else View.GONE
        top.visibility = v; bottom.visibility = v
    }

    private fun showWelcome() {
        val t = themes[theme]
        web.loadDataWithBaseURL(null, "<body style='background:${t.bg};color:${t.fg};font-family:sans-serif;padding:40px'><h2>Left Reader</h2><p>Tap <b>Open</b> to choose an EPUB from your storage.<br>Tap the center of the screen to show / hide the menu.</p>", "text/html", "utf-8", null)
    }

    private fun pickFile() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(i, 1)
    }

    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        val u = d?.data ?: return
        if (rc == 1 && res == RESULT_OK) {
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            openBook(u, false)
        }
    }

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

    private fun openBook(uri: Uri, restore: Boolean) {
        Thread {
            try {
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
                        .findAll(String(m[np]!!)).forEach { add(it.groupValues[2].replace(Regex("<[^>]*>"), ""), it.groupValues[1], base) }
                } else if (ncx != null) {
                    val np = res(dir, ncx.getAttribute("href")); val base = np.substringBeforeLast('/', "")
                    val pts = xml(m[np]!!).getElementsByTagName("navPoint")
                    for (i in 0 until pts.length) {
                        val p = pts.item(i) as Element
                        add(p.getElementsByTagName("text").item(0).textContent,
                            (p.getElementsByTagName("content").item(0) as Element).getAttribute("src"), base)
                    }
                }
                val title = opf.getElementsByTagName("dc:title").item(0)?.textContent ?: "Book"
                runOnUiThread {
                    files = m; spine = sp; toc = tl
                    idx = if (restore) prefs.getInt("idx", 0).coerceIn(0, (sp.size - 1).coerceAtLeast(0)) else 0
                    titleView.text = title
                    prefs.edit().putString("uri", uri.toString()).putInt("idx", idx).apply()
                    loadChapter()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Could not open EPUB: ${e.message}", Toast.LENGTH_LONG).show(); showWelcome() }
            }
        }.start()
    }

    private fun loadChapter() {
        if (spine.isEmpty()) return
        prefs.edit().putInt("idx", idx).apply()
        web.loadUrl("https://epub.local/" + spine[idx].split('/').joinToString("/") { Uri.encode(it) })
    }

    private fun next() {
        if (web.canScrollVertically(1)) web.pageDown(false)
        else if (idx < spine.size - 1) { idx++; loadChapter() }
    }
    private fun prev() {
        if (web.canScrollVertically(-1)) web.pageUp(false)
        else if (idx > 0) { idx--; loadChapter() }
    }

    private fun showToc() {
        if (toc.isEmpty()) { Toast.makeText(this, "No table of contents", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Contents")
            .setItems(toc.map { it.first }.toTypedArray()) { _, i -> idx = toc[i].second; loadChapter() }.show()
    }

    private fun css(): String {
        val t = themes[theme]
        val fam = if (font == 0) "" else {
            val n = fontNames[font]; "font-family:'$n',${if (n in serif) "serif" else "sans-serif"} !important;"
        }
        val w = if (bold) "font-weight:700 !important;" else ""
        val it = if (italic) "font-style:italic !important;" else ""
        return "html,body{background:${t.bg} !important;margin:0 !important}" +
            "body{padding:56px ${pad}px 72px ${pad}px !important;box-sizing:border-box !important;max-width:100% !important}" +
            "body,body *{text-align:left !important;text-indent:0 !important;color:${t.fg} !important;" +
            "line-height:${lh / 10.0} !important;background-color:transparent !important;$fam$w$it}" +
            "p,div,span,h1,h2,h3,h4,h5,h6,li{margin-left:0 !important;padding-left:0 !important}" +
            "p,div,span,li,td,blockquote{font-size:${size}px !important}" +
            "::first-letter{float:none !important;font-size:inherit !important}" +
            "img,svg{max-width:100% !important;height:auto !important}"
    }

    private fun inject() {
        if (spine.isEmpty()) return
        val js = """(function(){
          if(!document.getElementById('rsf')){var l=document.createElement('link');l.id='rsf';l.rel='stylesheet';
          l.href='https://fonts.googleapis.com/css2?family=Lora&family=Nunito&family=Noto+Sans&family=Open+Sans&family=Arbutus+Slab&family=Domine&family=Lato&display=swap';document.head.appendChild(l);}
          var s=document.getElementById('rs');if(!s){s=document.createElement('style');s.id='rs';document.head.appendChild(s);}
          s.textContent=${JSONObject.quote(css())};
          var RE=/^[\s\u00a0\u2000-\u200b\u3000]+/;
          document.querySelectorAll('p,div,h1,h2,h3,h4,h5,h6,li,blockquote').forEach(function(e){
            var w=document.createTreeWalker(e,4),n=w.nextNode();
            while(n){var v=n.nodeValue.replace(RE,'');n.nodeValue=v;if(v.length)break;n=w.nextNode();}
          });
          document.querySelectorAll('[align]').forEach(function(e){e.removeAttribute('align');});
        })();"""
        web.evaluateJavascript(js, null)
    }

    private fun changed() {
        prefs.edit().putInt("theme", theme).putInt("font", font).putBoolean("bold", bold)
            .putBoolean("italic", italic).putInt("size", size).putInt("lh", lh).putInt("pad", pad).apply()
        applyBars(); inject()
    }

    private fun showSettings() {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        fun label(s: String) = TextView(this).apply { text = s; setPadding(0, dp(12), 0, dp(2)) }
        l.addView(label("Background"))
        val row = LinearLayout(this)
        listOf("White", "Sepia", "Black").forEachIndexed { i, n ->
            row.addView(Button(this).apply { text = n; setOnClickListener { theme = i; changed() } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        l.addView(row)
        l.addView(label("Font"))
        l.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, fontNames)
            setSelection(font)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { if (pos != font) { font = pos; changed() } }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
        val style = LinearLayout(this)
        style.addView(CheckBox(this).apply { text = "Bold"; isChecked = bold; setOnCheckedChangeListener { _, c -> bold = c; changed() } }, LinearLayout.LayoutParams(0, -2, 1f))
        style.addView(CheckBox(this).apply { text = "Italic"; isChecked = italic; setOnCheckedChangeListener { _, c -> italic = c; changed() } }, LinearLayout.LayoutParams(0, -2, 1f))
        l.addView(style)
        fun seek(name: String, min: Int, max: Int, cur: Int, fmt: (Int) -> String, set: (Int) -> Unit) {
            val tv = label("$name: ${fmt(cur)}")
            l.addView(tv)
            l.addView(SeekBar(this).apply {
                this.max = max - min; progress = cur - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { tv.text = "$name: ${fmt(p + min)}"; if (u) { set(p + min); changed() } }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        seek("Font size", 12, 40, size, { "$it" }) { size = it }
        seek("Line height", 10, 30, lh, { "%.1f".format(it / 10.0) }) { lh = it }
        seek("Side padding", 0, 80, pad, { "$it" }) { pad = it }
        val d = AlertDialog.Builder(this).setView(ScrollView(this).apply { addView(l) }).setPositiveButton("Done", null).create()
        d.window?.apply { setGravity(Gravity.BOTTOM); clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        d.show()
    }
}
