package com.egyshow.iptv

import android.app.*
import android.os.*
import android.content.*
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import java.util.concurrent.ConcurrentHashMap
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class Channel(val name:String, val url:String, val group:String="", val logo:String="")

class MainActivity : Activity() {
    private val defaultPlaylist = "https://egyshow.com/iptv/index.m3u"
    private val channels = mutableListOf<Channel>()
    private val shown = mutableListOf<Channel>()
    private val favorites = mutableSetOf<String>()
    private lateinit var list: GridView
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var filter: Spinner
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var player: MediaPlayer
    private lateinit var libVlc: LibVLC
    private var current = -1
    private var playlistUrl = ""
    private var english = false
    private val logoCache = ConcurrentHashMap<String, Bitmap>()
    private val loadingLogos = ConcurrentHashMap.newKeySet<String>()
    private fun dp(v:Int)=(v * resources.displayMetrics.density).toInt()
    private fun rounded(color:Int, radius:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun dp(v:Int)=(v * resources.displayMetrics.density).toInt()
    private fun cardBg(color:Int)=android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius=dp(14).toFloat(); setStroke(dp(1),Color.rgb(43,57,76)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getSharedPreferences("iptv", MODE_PRIVATE)
        playlistUrl = prefs.getString("playlist", defaultPlaylist) ?: defaultPlaylist
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        libVlc = LibVLC(this, arrayListOf("--network-caching=1500", "--no-video-title-show"))
        player = MediaPlayer(libVlc)
        buildUi()
        loadPlaylist()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(12,16,24)); setPadding(12,8,12,8) }
        val header = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        val brand = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        val mark = TextView(this).apply { text="EG"; textSize=18f; typeface=android.graphics.Typeface.DEFAULT_BOLD; gravity=Gravity.CENTER; setTextColor(Color.WHITE); background=rounded(Color.rgb(205,35,49),10) }
        brand.addView(mark,LinearLayout.LayoutParams(dp(48),dp(42)))
        val brandText = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(9),0,0,0) }
        brandText.addView(TextView(this).apply { text="EGYSHOW"; textSize=21f; typeface=android.graphics.Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE) })
        brandText.addView(TextView(this).apply { text="IPTV  •  LIVE CHANNELS"; textSize=9f; typeface=android.graphics.Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(235,65,77)) })
        brand.addView(brandText)
        header.addView(brand,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("العربية / EN") { english=!english; refreshList() })
        header.addView(button("⚙") { editSource() })
        root.addView(header)
        root.addView(adWebView("""
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0c1018;text-align:center">
            <script>var atOptions={ 'key':'e221bdfd44d439c4b0cd8a3d93745882','format':'iframe','height':60,'width':468,'params':{} };</script>
            <script data-cfasync="false" src="https://bancadeltempoidea.org/22/e221bdfd44d439c4b0cd8a3d93745882"></script>
            </body></html>
        """, 60))
        videoLayout = VLCVideoLayout(this)
        root.addView(videoLayout, LinearLayout.LayoutParams(-1,0, 1.25f))
        val controls = LinearLayout(this).apply { gravity=Gravity.CENTER }
        controls.addView(button("◀ السابق") { playRelative(-1) })
        controls.addView(button("إيقاف") { player.stop() })
        controls.addView(button("التالي ▶") { playRelative(1) })
        root.addView(controls)
        root.addView(adWebView("""
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0c1018;text-align:center">
            <script>var atOptions={ 'key':'220d0e40b38592136c3d8d9ff3111157','format':'iframe','height':50,'width':320,'params':{} };</script>
            <script data-cfasync="false" src="https://bancadeltempoidea.org/22/220d0e40b38592136c3d8d9ff3111157"></script>
            </body></html>
        """, 50))
        status = TextView(this).apply { setTextColor(Color.LTGRAY); text="تحميل القنوات…"; setPadding(8,5,8,5) }
        root.addView(status)
        val row = LinearLayout(this)
        search = EditText(this).apply {
            hint="ابحث باسم القناة أو الدولة أو التصنيف…"
            setSingleLine(true); textSize=14f; setTextColor(Color.WHITE); setHintTextColor(Color.rgb(145,155,170))
            imeOptions=EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(13),0,dp(13),0); background=rounded(Color.rgb(25,34,49),12)
        }
        row.addView(search, LinearLayout.LayoutParams(0,56,1f))
        filter = Spinner(this)
        row.addView(filter, LinearLayout.LayoutParams(190,56))
        root.addView(row)
        list = GridView(this).apply { numColumns=2; horizontalSpacing=dp(10); verticalSpacing=dp(10); stretchMode=GridView.STRETCH_COLUMN_WIDTH; selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT); setPadding(8,8,8,8) }
        root.addView(list, LinearLayout.LayoutParams(-1,0,1f))
        root.addView(adWebView("""
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0c1018;text-align:center">
            <script async fetchpriority="high" data-cfasync="false" src="https://bancadeltempoidea.org/21/f2d83af2e65a70897bc7682d2a8aa66e"></script>
            <div id="container-f2d83af2e65a70897bc7682d2a8aa66e"></div>
            </body></html>
        """, 100))
        setContentView(root)
        search.addTextChangedListener(SimpleWatcher { refreshList() })
        filter.onItemSelectedListener = object: android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos:Int, id:Long) { refreshList() }
        }
        list.setOnItemClickListener { _,_,position,_ -> val c=shown[position]; current=channels.indexOf(c); play(c) }
        list.setOnItemLongClickListener { _,_,position,_ -> val c=shown[position]; if(!favorites.add(c.url)) favorites.remove(c.url); getSharedPreferences("iptv",0).edit().putStringSet("favorites",favorites).apply(); refreshList(); true }
    }

    private fun button(label:String, action:()->Unit) = Button(this).apply { text=label; textSize=12f; setOnClickListener { action() } }

    // Adsterra creatives are displayed in isolated WebViews. Ad clicks open the
    // device's default browser rather than navigating the IPTV app away.
    private fun adWebView(html:String, heightDp:Int): WebView {
        val web = WebView(this)
        web.setBackgroundColor(Color.TRANSPARENT)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadsImagesAutomatically = true
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        web.settings.setSupportMultipleWindows(false)
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val target = request?.url ?: return false
                val scheme = target.scheme?.lowercase(Locale.ROOT)
                if (scheme == "http" || scheme == "https") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, target)) } catch (_: Exception) {}
                    return true
                }
                return scheme != "about" && scheme != "data"
            }
            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                if (url.isNullOrBlank()) return false
                val uri = android.net.Uri.parse(url)
                val scheme = uri.scheme?.lowercase(Locale.ROOT)
                if (scheme == "http" || scheme == "https") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}
                    return true
                }
                return scheme != "about" && scheme != "data"
            }
        }
        web.loadDataWithBaseURL("https://bancadeltempoidea.org/", html, "text/html", "UTF-8", null)
        return web.apply {
            layoutParams = LinearLayout.LayoutParams(-1, (heightDp * resources.displayMetrics.density).toInt())
        }
    }

    private fun loadPlaylist() {
        status.text = "جارٍ تحميل قائمة القنوات…"
        Thread {
            try {
                val conn=URL(playlistUrl).openConnection() as HttpURLConnection
                conn.connectTimeout=15000; conn.readTimeout=25000; conn.setRequestProperty("User-Agent","EGYSHOW-IPTV/1.0")
                val text=conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }; conn.disconnect()
                val parsed=parseM3u(text)
                runOnUiThread {
                    channels.clear(); channels.addAll(parsed)
                    val groups= listOf("الكل / All","★ المفضلة") + channels.map { it.group.ifBlank { "Other" } }.distinct().sorted()
                    filter.adapter=ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, groups)
                    status.text="تم تحميل ${channels.size} قناة"
                    refreshList()
                }
            } catch(e:Exception) { runOnUiThread { status.text="تعذر تحميل القائمة: ${e.message}" } }
        }.start()
    }

    private fun parseM3u(data:String):List<Channel> {
        val out= mutableListOf<Channel>(); var name=""; var group=""; var logo=""
        data.lineSequence().forEach { raw ->
            val line=raw.trim()
            if(line.startsWith("#EXTINF",true)) {
                name=line.substringAfterLast(",","قناة").trim()
                group=Regex("""group-title="([^"]*)"""").find(line)?.groupValues?.get(1) ?: ""
                logo=Regex("""tvg-logo="([^"]*)"""").find(line)?.groupValues?.get(1) ?: ""
            } else if(line.isNotEmpty() && !line.startsWith("#") && (line.startsWith("http://") || line.startsWith("https://"))) {
                out.add(Channel(name.ifBlank { line },line,group,logo)); name=""; group=""; logo=""
            }
        }
        return out
    }

    private fun refreshList() {
        if(!::list.isInitialized) return
        val q=search.text.toString().lowercase(Locale.ROOT)
        val selected=filter.selectedItem?.toString() ?: "الكل / All"
        shown.clear()
        shown.addAll(channels.filter { c ->
            val matchesQuery=c.name.lowercase(Locale.ROOT).contains(q) || c.group.lowercase(Locale.ROOT).contains(q)
            val matchesGroup=when(selected) { "★ المفضلة" -> favorites.contains(c.url); "الكل / All" -> true; else -> c.group.ifBlank { "Other" }==selected }
            matchesQuery && matchesGroup
        })
        list.adapter=object:BaseAdapter() {
            override fun getCount()=shown.size
            override fun getItem(position:Int)=shown[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int, convertView:View?, parent:android.view.ViewGroup?):View {
                val c=shown[position]
                val selected=channels.getOrNull(current)?.url==c.url
                val card=LinearLayout(this@MainActivity).apply {
                    orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
                    setPadding(dp(10),dp(10),dp(10),dp(10)); minimumHeight=dp(132)
                    background=cardBg(if(selected) Color.rgb(62,30,42) else Color.rgb(20,28,42))
                }
                val logo=ImageView(this@MainActivity).apply {
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(5),dp(5),dp(5),dp(5))
                    background=rounded(Color.rgb(36,49,69),13)
                    tag=c.logo
                }
                val fallback=TextView(this@MainActivity).apply {
                    text=c.name.take(1).uppercase(Locale.ROOT); textSize=27f
                    typeface=android.graphics.Typeface.DEFAULT_BOLD; gravity=Gravity.CENTER
                    setTextColor(Color.WHITE); background=rounded(Color.rgb(43,58,80),13)
                }
                val logoFrame=FrameLayout(this@MainActivity)
                logoFrame.addView(fallback,FrameLayout.LayoutParams(-1,-1))
                logoFrame.addView(logo,FrameLayout.LayoutParams(-1,-1))
                card.addView(logoFrame,LinearLayout.LayoutParams(dp(66),dp(66)))
                if(c.logo.isNotBlank()) loadChannelLogo(c.logo,logo,fallback)
                card.addView(TextView(this@MainActivity).apply {
                    text=c.name; textSize=13f; typeface=android.graphics.Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
                    gravity=Gravity.CENTER; maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(0,dp(8),0,dp(3))
                })
                card.addView(TextView(this@MainActivity).apply {
                    text=if(c.group.isBlank()) "قناة مباشرة" else c.group; textSize=10f
                    setTextColor(Color.LTGRAY); gravity=Gravity.CENTER; maxLines=1
                })
                return card
            }
        }
        status.text=if(shown.isEmpty()) "لا توجد نتائج مطابقة — جرّب كلمة بحث أخرى" else shown.size.toString()+" نتيجة من "+channels.size+" قناة"
    }

    private fun loadChannelLogo(url:String, image:ImageView, fallback:View) {
        val cached=logoCache[url]
        if(cached!=null) { image.setImageBitmap(cached); image.visibility=View.VISIBLE; fallback.visibility=View.GONE; return }
        if(!loadingLogos.add(url)) return
        Thread {
            var bitmap:Bitmap?=null
            try {
                val connection=URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout=7000; connection.readTimeout=7000
                connection.setRequestProperty("User-Agent","EGYSHOW-IPTV/1.0")
                connection.inputStream.use { bitmap=BitmapFactory.decodeStream(it) }
                connection.disconnect()
            } catch(_:Exception) {}
            loadingLogos.remove(url)
            if(bitmap!=null) {
                logoCache[url]=bitmap!!
                runOnUiThread {
                    if(image.tag==url) { image.setImageBitmap(bitmap); image.visibility=View.VISIBLE; fallback.visibility=View.GONE }
                }
            }
        }.start()
    }

    private fun play(c:Channel) {
        try {
            player.stop()
            val media=Media(libVlc, android.net.Uri.parse(c.url))
            media.setHWDecoderEnabled(true,false)
            player.media=media; media.release()
            player.attachViews(videoLayout,null,false,false)
            player.play()
            status.text="يعمل الآن: ${c.name}"
        } catch(e:Exception) { status.text="خطأ في التشغيل: ${e.message}" }
    }
    private fun playRelative(step:Int) { if(channels.isEmpty()) return; current=(current+step+channels.size)%channels.size; play(channels[current]) }

    private fun editSource() {
        val input=EditText(this).apply { setText(playlistUrl); setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("مصدر قائمة M3U").setMessage("يمكنك تغيير الرابط لاحقاً دون تحديث التطبيق").setView(input)
            .setPositiveButton("حفظ وتحميل") { _,_ -> playlistUrl=input.text.toString().trim(); getSharedPreferences("iptv",0).edit().putString("playlist",playlistUrl).apply(); loadPlaylist() }
            .setNegativeButton("إلغاء",null).show()
    }

    override fun onDestroy() { if(::player.isInitialized) { player.stop(); player.detachViews(); player.release() }; if(::libVlc.isInitialized) libVlc.release(); super.onDestroy() }
}

class SimpleWatcher(val changed:()->Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { changed() }
    override fun afterTextChanged(s:android.text.Editable?) {}
}
