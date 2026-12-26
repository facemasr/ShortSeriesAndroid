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
    private var appLanguage = "en"
    private val languages = listOf("en","ar","fr","pt","es","de","it","tr","ru","hi","id","zh")
    private val languageNames = listOf("English","العربية","Français","Português","Español","Deutsch","Italiano","Türkçe","Русский","हिन्दी","Bahasa Indonesia","中文")
    private val adHandler = Handler(Looper.getMainLooper())
    private var adCountdown = 15
    private var adIntervalMinutes = 5
    private var playerAdContainer: FrameLayout? = null
    private var playerAdTimer: TextView? = null
    private var playerAdWeb: WebView? = null
    private var playerAdRunnable: Runnable? = null
    private var adScheduleRunnable: Runnable? = null
    private fun tr(key:String):String {
        val data = mapOf(
            "en" to listOf("Explore channels","Search channels or categories…","No matching channels","Live TV","Close"),
            "ar" to listOf("استكشف القنوات","ابحث عن قناة أو قسم…","لا توجد نتائج مطابقة","البث المباشر","إغلاق"),
            "fr" to listOf("Explorer les chaînes","Rechercher des chaînes ou catégories…","Aucun résultat","TV en direct","Fermer"),
            "pt" to listOf("Explorar canais","Pesquisar canais ou categorias…","Nenhum resultado","TV ao vivo","Fechar"),
            "es" to listOf("Explorar canales","Buscar canales o categorías…","Sin resultados","TV en vivo","Cerrar"),
            "de" to listOf("Kanäle entdecken","Kanäle oder Kategorien suchen…","Keine Treffer","Live-TV","Schließen"),
            "it" to listOf("Esplora canali","Cerca canali o categorie…","Nessun risultato","TV in diretta","Chiudi"),
            "tr" to listOf("Kanalları keşfet","Kanal veya kategori ara…","Sonuç bulunamadı","Canlı TV","Kapat"),
            "ru" to listOf("Обзор каналов","Поиск каналов или категорий…","Ничего не найдено","Прямой эфир","Закрыть"),
            "hi" to listOf("चैनल देखें","चैनल या श्रेणी खोजें…","कोई परिणाम नहीं","लाइव टीवी","बंद करें"),
            "id" to listOf("Jelajahi saluran","Cari saluran atau kategori…","Tidak ada hasil","TV Langsung","Tutup"),
            "zh" to listOf("浏览频道","搜索频道或分类…","没有匹配结果","直播电视","关闭")
        )
        val index=when(key) { "explore"->0; "search"->1; "empty"->2; "live"->3; else->4 }
        return data[appLanguage]?.get(index) ?: data["en"]!![index]
    }
    private val logoCache = ConcurrentHashMap<String, Bitmap>()
    private val loadingLogos = ConcurrentHashMap.newKeySet<String>()
    private fun dp(v:Int)=(v * resources.displayMetrics.density).toInt()
    private fun rounded(color:Int, radius:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun cardBg(color:Int)=android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius=dp(14).toFloat(); setStroke(dp(1),Color.rgb(43,57,76)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getSharedPreferences("iptv", MODE_PRIVATE)
        playlistUrl = prefs.getString("playlist", defaultPlaylist) ?: defaultPlaylist
        favorites.addAll(prefs.getStringSet("favorites", emptySet()) ?: emptySet())
        appLanguage = prefs.getString("language","en") ?: "en"
        adIntervalMinutes = prefs.getInt("ad_interval",5)
        libVlc = LibVLC(this, arrayListOf("--network-caching=1500", "--no-video-title-show"))
        player = MediaPlayer(libVlc)
        buildUi()
        loadPlaylist()
    }

    private lateinit var mainRoot: View
    private var selectedGroup = "الكل / All"
    private var playerScreen = false
    private var isFullscreen = false

    private fun buildUi() {
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(7,11,19))
            setPadding(dp(16),dp(12),dp(16),dp(8))
        }
        val header=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(0,0,0,dp(12)) }
        val mark=TextView(this).apply {
            text="EG"
            textSize=19f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            gravity=Gravity.CENTER
            setTextColor(Color.WHITE)
            background=GradientDrawable().apply {
                colors=intArrayOf(Color.rgb(236,38,58),Color.rgb(151,17,39))
                cornerRadius=dp(13).toFloat()
            }
        }
        header.addView(mark,LinearLayout.LayoutParams(dp(48),dp(48)))
        val identity=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(11),0,0,0) }
        identity.addView(TextView(this).apply {
            text="EGYSHOW"
            textSize=20f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            letterSpacing=.06f
        })
        identity.addView(TextView(this).apply {
            text="YOUR WORLD OF LIVE TV"
            textSize=9f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(238,67,83))
            letterSpacing=.12f
        })
        header.addView(identity,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(playerButton("🌐",false) { chooseLanguage() },LinearLayout.LayoutParams(dp(44),dp(44)).apply { marginEnd=dp(6) })
        header.addView(playerButton("⚙",false) { editSource() },LinearLayout.LayoutParams(dp(44),dp(44)))
        root.addView(header)

        root.addView(adWebView("""<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0a0e16;text-align:center"><script>var atOptions={ 'key':'e221bdfd44d439c4b0cd8a3d93745882','format':'iframe','height':60,'width':468,'params':{} };</script><script data-cfasync="false" src="https://bancadeltempoidea.org/22/e221bdfd44d439c4b0cd8a3d93745882"></script></body></html>""",60),LinearLayout.LayoutParams(-1,dp(60)).apply { bottomMargin=dp(14) })

        root.addView(TextView(this).apply {
            text=tr("explore")
            textSize=23f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0,dp(2),0,dp(3))
        })
        root.addView(TextView(this).apply {
            text="Discover channels from around the world"
            textSize=12f
            setTextColor(Color.rgb(139,153,174))
            setPadding(0,0,0,dp(12))
        })

        search=EditText(this).apply {
            hint=tr("search")
            setSingleLine(true)
            textSize=14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(137,150,170))
            imeOptions=EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(16),0,dp(16),0)
            background=GradientDrawable().apply {
                setColor(Color.rgb(19,28,43))
                cornerRadius=dp(13).toFloat()
                setStroke(dp(1),Color.rgb(44,59,80))
            }
            compoundDrawablePadding=dp(8)
        }
        root.addView(search,LinearLayout.LayoutParams(-1,dp(50)).apply { bottomMargin=dp(10) })

        filter=Spinner(this).apply {
            background=GradientDrawable().apply {
                setColor(Color.rgb(19,28,43))
                cornerRadius=dp(11).toFloat()
                setStroke(dp(1),Color.rgb(44,59,80))
            }
            setPadding(dp(8),0,dp(8),0)
        }
        root.addView(filter,LinearLayout.LayoutParams(-1,dp(44)).apply { bottomMargin=dp(8) })

        status=TextView(this).apply {
            setTextColor(Color.rgb(153,169,191))
            text="Loading channels…"
            textSize=11f
            setPadding(dp(3),dp(4),dp(3),dp(7))
        }
        root.addView(status)

        list=GridView(this).apply {
            numColumns=2
            horizontalSpacing=dp(11)
            verticalSpacing=dp(11)
            stretchMode=GridView.STRETCH_COLUMN_WIDTH
            selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            setPadding(0,dp(4),0,dp(10))
        }
        root.addView(list,LinearLayout.LayoutParams(-1,0,1f))

        root.addView(adWebView("""<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0a0e16;text-align:center"><script async fetchpriority="high" data-cfasync="false" src="https://bancadeltempoidea.org/21/f2d83af2e65a70897bc7682d2a8aa66e"></script><div id="container-f2d83af2e65a70897bc7682d2a8aa66e"></div></body></html>""",70),LinearLayout.LayoutParams(-1,dp(70)).apply { topMargin=dp(8) })

        val nav=LinearLayout(this).apply {
            gravity=Gravity.CENTER
            setPadding(0,dp(8),0,0)
        }
        nav.addView(playerButton("⌂  HOME",true) { selectedGroup="الكل / All"; if(::filter.isInitialized && filter.adapter!=null) filter.setSelection(0); refreshList() },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        nav.addView(playerButton("★  FAVORITES",false) {
            val index=(0 until (filter.adapter?.count ?: 0)).firstOrNull { filter.adapter.getItem(it).toString()=="★ المفضلة" } ?: -1
            if(index>=0) filter.setSelection(index)
        },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        nav.addView(playerButton("SETTINGS",false) { editSource() },LinearLayout.LayoutParams(0,dp(42),1f))
        root.addView(nav)

        mainRoot=root
        setContentView(mainRoot)
        search.addTextChangedListener(SimpleWatcher { refreshList() })
        filter.onItemSelectedListener=object: android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p:android.widget.AdapterView<*>?) {}
            override fun onItemSelected(p:android.widget.AdapterView<*>?,v:View?,pos:Int,id:Long) {
                selectedGroup=filter.selectedItem?.toString() ?: "الكل / All"
                refreshList()
            }
        }
        list.setOnItemClickListener { _,_,position,_ ->
            val ch=shown[position]
            current=channels.indexOf(ch)
            play(ch)
        }
        list.setOnItemLongClickListener { _,_,position,_ ->
            val ch=shown[position]
            if(!favorites.add(ch.url)) favorites.remove(ch.url)
            getSharedPreferences("iptv",0).edit().putStringSet("favorites",favorites).apply()
            refreshList()
            Toast.makeText(this,if(favorites.contains(ch.url)) "Added to favorites" else "Removed from favorites",Toast.LENGTH_SHORT).show()
            true
        }
    }

    private var playerVideoFrame: FrameLayout? = null
    private var playerHeader: View? = null
    private var playerInfo: View? = null
    private var playerControls: View? = null
    private var playerOptions: View? = null
    private var playerVideoHeight = 0

    private fun showPlayerScreen(channel:Channel) {
        playerScreen=true
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(7,10,16))
            setPadding(dp(12),dp(8),dp(12),dp(10))
        }
        val top=LinearLayout(this).apply {
            gravity=Gravity.CENTER_VERTICAL
            setPadding(0,0,0,dp(8))
        }
        val back=playerButton("‹  CHANNELS", false) { closePlayer() }
        top.addView(back,LinearLayout.LayoutParams(dp(112),dp(42)))
        val title=TextView(this).apply {
            text=channel.name
            textSize=15f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity=Gravity.CENTER
            maxLines=1
            ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(dp(8),0,dp(8),0)
        }
        top.addView(title,LinearLayout.LayoutParams(0,dp(42),1f))
        top.addView(playerButton("⛶", false) { toggleFullscreen() },LinearLayout.LayoutParams(dp(46),dp(42)))
        playerHeader=top
        root.addView(top)

        val videoFrame=FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            background=GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius=dp(12).toFloat()
                setStroke(dp(1),Color.rgb(48,57,72))
            }
            clipToOutline=true
        }
        videoLayout=VLCVideoLayout(this).apply { setBackgroundColor(Color.BLACK) }
        videoFrame.addView(videoLayout,FrameLayout.LayoutParams(-1,-1))
        playerAdContainer=FrameLayout(this).apply {
            background=cardBg(Color.rgb(18,24,37))
            elevation=dp(8).toFloat()
            visibility=View.GONE
        }
        videoFrame.addView(playerAdContainer,FrameLayout.LayoutParams(-1,dp(68),Gravity.TOP))
        playerVideoFrame=videoFrame
        playerVideoHeight=((resources.displayMetrics.widthPixels-dp(24))*9f/16f).toInt()
        root.addView(videoFrame,LinearLayout.LayoutParams(-1,playerVideoHeight).apply { bottomMargin=dp(12) })
        buildPlayerAd()
        schedulePlayerAd()

        val info=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(4),dp(2),dp(4),dp(10))
        }
        info.addView(TextView(this).apply {
            text="● LIVE NOW"
            textSize=10f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(244,65,82))
        })
        info.addView(TextView(this).apply {
            text=channel.name
            textSize=17f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            maxLines=2
            ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(0,dp(3),0,0)
        })
        playerInfo=info
        root.addView(info)

        val controls=LinearLayout(this).apply {
            gravity=Gravity.CENTER
            orientation=LinearLayout.HORIZONTAL
        }
        controls.addView(playerButton("⏮",false) { playRelative(-1) },LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd=dp(5) })
        controls.addView(playerButton("■  STOP",false) { player.stop(); Toast.makeText(this@MainActivity,"Playback stopped",Toast.LENGTH_SHORT).show() },LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd=dp(5) })
        controls.addView(playerButton("▶  / Ⅱ",true) { if(player.isPlaying) player.pause() else player.play() },LinearLayout.LayoutParams(0,dp(48),1f).apply { marginEnd=dp(5) })
        controls.addView(playerButton("⏭",false) { playRelative(1) },LinearLayout.LayoutParams(0,dp(48),1f))
        playerControls=controls
        root.addView(controls)

        val options=LinearLayout(this).apply {
            gravity=Gravity.CENTER
            orientation=LinearLayout.HORIZONTAL
            setPadding(0,dp(10),0,0)
        }
        options.addView(playerButton("PORTRAIT",false) { requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        options.addView(playerButton("LANDSCAPE",false) { requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        options.addView(playerButton("FULL SCREEN",true) { toggleFullscreen() },LinearLayout.LayoutParams(0,dp(42),1f))
        playerOptions=options
        root.addView(options)

        setContentView(root)
        player.detachViews()
        player.attachViews(videoLayout,null,false,false)
    }

    private fun playerButton(label:String, accent:Boolean, action:()->Unit):Button {
        return Button(this).apply {
            text=label
            textSize=10f
            isAllCaps=false
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background=GradientDrawable().apply {
                setColor(if(accent) Color.rgb(190,30,48) else Color.rgb(27,37,53))
                cornerRadius=dp(9).toFloat()
                setStroke(dp(1),if(accent) Color.rgb(230,58,72) else Color.rgb(55,68,88))
            }
            stateListAnimator=null
            setPadding(dp(4),0,dp(4),0)
            setOnClickListener { action() }
        }
    }

    private fun closePlayer() {
        if(::player.isInitialized) { player.stop(); player.detachViews() }
        playerScreen=false; isFullscreen=false; playerVideoFrame=null; playerHeader=null; playerInfo=null; playerControls=null; playerOptions=null; stopPlayerAdTimers(); playerAdWeb?.destroy(); playerAdWeb=null; playerAdContainer=null; window.decorView.systemUiVisibility=0
        requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setContentView(mainRoot); refreshList()
    }

    private fun toggleFullscreen() {
        isFullscreen=!isFullscreen
        window.decorView.systemUiVisibility=if(isFullscreen) (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) else 0
        playerAdContainer?.visibility=if(isFullscreen) View.GONE else View.VISIBLE
        val chromeVisibility=if(isFullscreen) View.GONE else View.VISIBLE
        playerHeader?.visibility=chromeVisibility
        playerInfo?.visibility=chromeVisibility
        playerControls?.visibility=chromeVisibility
        playerOptions?.visibility=chromeVisibility
        playerVideoFrame?.let { frame ->
            val lp=frame.layoutParams
            lp.height=if(isFullscreen) LinearLayout.LayoutParams.MATCH_PARENT else playerVideoHeight
            frame.layoutParams=lp
        }
    }
    private fun chooseLanguage() {
        val index=languages.indexOf(appLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Choose language / اختر اللغة")
            .setSingleChoiceItems(languageNames.toTypedArray(),index) { dialog,which ->
                appLanguage=languages[which]
                getSharedPreferences("iptv",0).edit().putString("language",appLanguage).apply()
                dialog.dismiss(); recreate()
            }.setNegativeButton(tr("close"),null).show()
    }
    private fun buildPlayerAd() {
        val box=playerAdContainer ?: return
        val row=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),dp(4),dp(5),dp(4)) }
        row.addView(TextView(this).apply { text="AD"; setTextColor(Color.WHITE); textSize=10f; gravity=Gravity.CENTER; background=rounded(Color.rgb(220,30,48),7) },LinearLayout.LayoutParams(dp(28),dp(24)))
        playerAdWeb=adWebView("""<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#111623;text-align:center"><script>var atOptions={ 'key':'220d0e40b38592136c3d8d9ff3111157','format':'iframe','height':50,'width':320,'params':{} };</script><script data-cfasync="false" src="https://bancadeltempoidea.org/22/220d0e40b38592136c3d8d9ff3111157"></script></body></html>""",50)
        row.addView(playerAdWeb,LinearLayout.LayoutParams(0,dp(55),1f))
        val controls=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER }
        playerAdTimer=TextView(this).apply { text="15s"; textSize=10f; setTextColor(Color.WHITE); gravity=Gravity.CENTER }
        controls.addView(playerAdTimer)
        controls.addView(button("✕") { hidePlayerAd() })
        row.addView(controls,LinearLayout.LayoutParams(dp(42),-1))
        box.addView(row,FrameLayout.LayoutParams(-1,-1))
    }
    private fun showPlayerAd() {
        if(!playerScreen || isFullscreen || playerAdContainer==null) return
        playerAdContainer?.visibility=View.VISIBLE
        adCountdown=15; playerAdTimer?.text="15s"
        playerAdRunnable=object:Runnable { override fun run() {
            adCountdown--
            if(adCountdown<=0) hidePlayerAd()
            else { playerAdTimer?.text=adCountdown.toString()+"s"; adHandler.postDelayed(this,1000) }
        } }
        adHandler.postDelayed(playerAdRunnable!!,1000)
    }
    private fun hidePlayerAd() {
        playerAdRunnable?.let { adHandler.removeCallbacks(it) }; playerAdRunnable=null
        playerAdContainer?.visibility=View.GONE
    }
    private fun schedulePlayerAd() {
        adScheduleRunnable?.let { adHandler.removeCallbacks(it) }
        adScheduleRunnable=object:Runnable { override fun run() {
            if(playerScreen && !isFullscreen) showPlayerAd()
            adHandler.postDelayed(this,adIntervalMinutes*60_000L)
        } }
        adHandler.postDelayed(adScheduleRunnable!!,1000)
    }
    private fun stopPlayerAdTimers() {
        playerAdRunnable?.let { adHandler.removeCallbacks(it) }
        adScheduleRunnable?.let { adHandler.removeCallbacks(it) }
        playerAdRunnable=null; adScheduleRunnable=null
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
                    val smartCategories=listOf("⚽ الرياضة","🎬 الأفلام والمسلسلات","📰 الأخبار","🧒 الأطفال")
                    val availableCategories=smartCategories.filter { category -> channels.any { categoryFor(it.group)==category } }
                    val rawGroups=channels.map { it.group.ifBlank { "أخرى / Other" } }.distinct().sorted()
                    val groups=listOf("الكل / All","★ المفضلة") + availableCategories + rawGroups
                    filter.adapter=ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, groups)
                    selectedGroup="الكل / All"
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

    private fun categoryFor(group:String):String {
        val g=group.lowercase(Locale.ROOT)
        return when {
            listOf("sport","football","soccer","bein","ssc","رياض","مبار","كورة","كرة").any { g.contains(it) } -> "⚽ الرياضة"
            listOf("movie","film","series","drama","cinema","مسلسل","أفلام","افلام","دراما","سينما").any { g.contains(it) } -> "🎬 الأفلام والمسلسلات"
            listOf("news","اخبار","أخبار").any { g.contains(it) } -> "📰 الأخبار"
            listOf("kids","children","cartoon","طفل","أطفال","اطفال","كرتون").any { g.contains(it) } -> "🧒 الأطفال"
            else -> ""
        }
    }

    private fun refreshList() {
        if(!::list.isInitialized) return
        val q=search.text.toString().lowercase(Locale.ROOT)
        val selected=selectedGroup
        shown.clear()
        shown.addAll(channels.filter { ch ->
            val matchesQuery=ch.name.contains(q,true) || ch.group.contains(q,true)
            val matchesGroup=when(selected) {
                "★ المفضلة" -> favorites.contains(ch.url)
                "الكل / All" -> true
                "⚽ الرياضة","🎬 الأفلام والمسلسلات","📰 الأخبار","🧒 الأطفال" -> categoryFor(ch.group)==selected
                else -> ch.group.ifBlank { "أخرى / Other" }==selected
            }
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
        status.text=if(shown.isEmpty()) tr("empty") else shown.size.toString()+" / "+channels.size+" channels"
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
            if(!playerScreen) showPlayerScreen(c)
            player.stop()
            val media=Media(libVlc,android.net.Uri.parse(c.url))
            media.setHWDecoderEnabled(true,false)
            player.media=media
            media.release()
            player.play()
        } catch(e:Exception) { Toast.makeText(this,"تعذر تشغيل القناة: ${e.message}",Toast.LENGTH_LONG).show() }
    }

    private fun playRelative(step:Int) { if(channels.isEmpty()) return; current=(current+step+channels.size)%channels.size; play(channels[current]) }

    private fun editSource() {
        val input=EditText(this).apply { setText(playlistUrl); setSingleLine(true) }
        val interval=Spinner(this)
        interval.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,listOf("Every 5 minutes","Every 10 minutes"))
        interval.setSelection(if(adIntervalMinutes==10) 1 else 0)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(8),dp(20),dp(8))
            addView(TextView(this@MainActivity).apply { text="M3U playlist URL" })
            addView(input)
            addView(TextView(this@MainActivity).apply { text="In-player ad frequency"; setPadding(0,dp(12),0,dp(4)) })
            addView(interval)
        }
        AlertDialog.Builder(this).setTitle("EGYSHOW IPTV settings")
            .setMessage("Choose the playlist source and how often the player ad appears.")
            .setView(panel)
            .setPositiveButton("Save") { _,_ ->
                playlistUrl=input.text.toString().trim()
                adIntervalMinutes=if(interval.selectedItemPosition==1) 10 else 5
                getSharedPreferences("iptv",0).edit().putString("playlist",playlistUrl).putInt("ad_interval",adIntervalMinutes).apply()
                if(playerScreen) schedulePlayerAd()
                loadPlaylist()
            }.setNegativeButton("Cancel",null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if(playerScreen) closePlayer() else super.onBackPressed() }

    override fun onDestroy() { stopPlayerAdTimers(); playerAdWeb?.destroy(); if(::player.isInitialized) { player.stop(); player.detachViews(); player.release() }; if(::libVlc.isInitialized) libVlc.release(); super.onDestroy() }
}

class SimpleWatcher(val changed:()->Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { changed() }
    override fun afterTextChanged(s:android.text.Editable?) {}
}
