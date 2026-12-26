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
    private lateinit var categoryStrip: LinearLayout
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
        val words=mapOf(
            "en" to listOf("Explore channels","Search channels or categories…","No matching channels","Live TV","Close","Discover live television from around the world","HOME","FAVORITES","SETTINGS","All channels","Other","LIVE NOW","CHANNELS","STOP","PORTRAIT","LANDSCAPE","FULL SCREEN","M3U playlist URL","In-player ad frequency","Every 5 minutes","Every 10 minutes","Save","Cancel","Added to favorites","Removed from favorites","Loading channels…","Unable to load playlist"),
            "ar" to listOf("استكشف القنوات","ابحث عن قناة أو قسم…","لا توجد نتائج مطابقة","البث المباشر","إغلاق","اكتشف قنوات تلفزيونية مباشرة من حول العالم","الرئيسية","المفضلة","الإعدادات","كل القنوات","أخرى","يبث الآن","القنوات","إيقاف","طولي","عرضي","ملء الشاشة","رابط قائمة M3U","تكرار إعلان المشغّل","كل 5 دقائق","كل 10 دقائق","حفظ","إلغاء","أُضيفت إلى المفضلة","أُزيلت من المفضلة","جارٍ تحميل القنوات…","تعذر تحميل القائمة"),
            "fr" to listOf("Explorer les chaînes","Rechercher des chaînes ou catégories…","Aucune chaîne correspondante","TV en direct","Fermer","Découvrez des chaînes du monde entier","ACCUEIL","FAVORIS","PARAMÈTRES","Toutes les chaînes","Autres","EN DIRECT","CHAÎNES","ARRÊTER","PORTRAIT","PAYSAGE","PLEIN ÉCRAN","URL de la liste M3U","Fréquence des publicités","Toutes les 5 minutes","Toutes les 10 minutes","Enregistrer","Annuler","Ajouté aux favoris","Retiré des favoris","Chargement des chaînes…","Impossible de charger la liste"),
            "pt" to listOf("Explorar canais","Pesquisar canais ou categorias…","Nenhum canal correspondente","TV ao vivo","Fechar","Descubra canais ao vivo do mundo todo","INÍCIO","FAVORITOS","CONFIGURAÇÕES","Todos os canais","Outros","AO VIVO","CANAIS","PARAR","RETRATO","PAISAGEM","TELA CHEIA","URL da lista M3U","Frequência dos anúncios","A cada 5 minutos","A cada 10 minutos","Salvar","Cancelar","Adicionado aos favoritos","Removido dos favoritos","Carregando canais…","Não foi possível carregar a lista"),
            "es" to listOf("Explorar canales","Buscar canales o categorías…","No hay canales coincidentes","TV en directo","Cerrar","Descubre canales en directo de todo el mundo","INICIO","FAVORITOS","AJUSTES","Todos los canales","Otros","EN DIRECTO","CANALES","DETENER","VERTICAL","HORIZONTAL","PANTALLA COMPLETA","URL de lista M3U","Frecuencia de anuncios","Cada 5 minutos","Cada 10 minutos","Guardar","Cancelar","Añadido a favoritos","Eliminado de favoritos","Cargando canales…","No se pudo cargar la lista"),
            "de" to listOf("Kanäle entdecken","Kanäle oder Kategorien suchen…","Keine passenden Kanäle","Live-TV","Schließen","Entdecke Live-TV-Kanäle aus aller Welt","START","FAVORITEN","EINSTELLUNGEN","Alle Kanäle","Andere","LIVE","KANÄLE","STOPP","HOCHFORMAT","QUERFORMAT","VOLLBILD","M3U-Playlist-URL","Werbeintervall","Alle 5 Minuten","Alle 10 Minuten","Speichern","Abbrechen","Zu Favoriten hinzugefügt","Aus Favoriten entfernt","Kanäle werden geladen…","Playlist konnte nicht geladen werden"),
            "it" to listOf("Esplora canali","Cerca canali o categorie…","Nessun canale corrispondente","TV in diretta","Chiudi","Scopri canali in diretta da tutto il mondo","HOME","PREFERITI","IMPOSTAZIONI","Tutti i canali","Altro","IN DIRETTA","CANALI","STOP","VERTICALE","ORIZZONTALE","SCHERMO INTERO","URL playlist M3U","Frequenza annunci","Ogni 5 minuti","Ogni 10 minuti","Salva","Annulla","Aggiunto ai preferiti","Rimosso dai preferiti","Caricamento canali…","Impossibile caricare la playlist"),
            "tr" to listOf("Kanalları keşfet","Kanal veya kategori ara…","Eşleşen kanal yok","Canlı TV","Kapat","Dünyanın dört bir yanından canlı kanalları keşfet","ANA SAYFA","FAVORİLER","AYARLAR","Tüm kanallar","Diğer","CANLI","KANALLAR","DURDUR","DİKEY","YATAY","TAM EKRAN","M3U oynatma listesi URL'si","Reklam sıklığı","5 dakikada bir","10 dakikada bir","Kaydet","İptal","Favorilere eklendi","Favorilerden kaldırıldı","Kanallar yükleniyor…","Liste yüklenemedi"),
            "ru" to listOf("Обзор каналов","Поиск каналов или категорий…","Каналы не найдены","Прямой эфир","Закрыть","Откройте для себя телеканалы со всего мира","ГЛАВНАЯ","ИЗБРАННОЕ","НАСТРОЙКИ","Все каналы","Другое","В ЭФИРЕ","КАНАЛЫ","СТОП","ПОРТРЕТ","АЛЬБОМ","НА ВЕСЬ ЭКРАН","URL списка M3U","Частота рекламы","Каждые 5 минут","Каждые 10 минут","Сохранить","Отмена","Добавлено в избранное","Удалено из избранного","Загрузка каналов…","Не удалось загрузить список"),
            "hi" to listOf("चैनल देखें","चैनल या श्रेणी खोजें…","कोई मिलान वाला चैनल नहीं","लाइव टीवी","बंद करें","दुनिया भर के लाइव चैनल खोजें","होम","पसंदीदा","सेटिंग्स","सभी चैनल","अन्य","लाइव","चैनल","रोकें","पोर्ट्रेट","लैंडस्केप","पूर्ण स्क्रीन","M3U प्लेलिस्ट URL","विज्ञापन अंतराल","हर 5 मिनट","हर 10 मिनट","सहेजें","रद्द करें","पसंदीदा में जोड़ा गया","पसंदीदा से हटाया गया","चैनल लोड हो रहे हैं…","प्लेलिस्ट लोड नहीं हो सकी"),
            "id" to listOf("Jelajahi saluran","Cari saluran atau kategori…","Tidak ada saluran yang cocok","TV Langsung","Tutup","Temukan saluran langsung dari seluruh dunia","BERANDA","FAVORIT","PENGATURAN","Semua saluran","Lainnya","LIVE","SALURAN","BERHENTI","POTRET","LANDSKAP","LAYAR PENUH","URL daftar putar M3U","Frekuensi iklan","Setiap 5 menit","Setiap 10 menit","Simpan","Batal","Ditambahkan ke favorit","Dihapus dari favorit","Memuat saluran…","Gagal memuat daftar"),
            "zh" to listOf("浏览频道","搜索频道或分类…","没有匹配的频道","直播电视","关闭","探索来自世界各地的直播频道","首页","收藏","设置","所有频道","其他","直播中","频道","停止","竖屏","横屏","全屏","M3U播放列表网址","广告频率","每5分钟","每10分钟","保存","取消","已添加到收藏","已从收藏中移除","正在加载频道…","无法加载播放列表")
        )
        val index=when(key) {
            "explore"->0; "search"->1; "empty"->2; "live"->3; "close"->4; "discover"->5
            "home"->6; "favorites"->7; "settings"->8; "all"->9; "other"->10; "live_now"->11
            "channels"->12; "stop"->13; "portrait"->14; "landscape"->15; "fullscreen"->16
            "playlist_url"->17; "ad_frequency"->18; "five"->19; "ten"->20; "save"->21; "cancel"->22
            "fav_add"->23; "fav_remove"->24; "loading"->25; "load_error"->26; else->0
        }
        return words[appLanguage]?.get(index) ?: words["en"]!![index]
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
        libVlc = LibVLC(this, arrayListOf("--network-caching=4500", "--live-caching=4500", "--file-caching=2500", "--disc-caching=2500", "--no-video-title-show", "--clock-jitter=0", "--clock-synchro=0"))
        player = MediaPlayer(libVlc)
        showBrandSplash()
        Handler(Looper.getMainLooper()).postDelayed({
            if(!isFinishing) { buildUi(); loadPlaylist() }
        }, 1700)
    }

    private fun showBrandSplash() {
        val root=FrameLayout(this).apply {
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(5,7,14),Color.rgb(25,7,16),Color.rgb(5,7,14)))
        }
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER }
        content.addView(TextView(this).apply {
            text="▶"; textSize=58f; gravity=Gravity.CENTER; setTextColor(Color.WHITE)
            background=GradientDrawable().apply { colors=intArrayOf(Color.rgb(255,35,55),Color.rgb(125,5,25)); cornerRadius=dp(30).toFloat(); setStroke(dp(2),Color.rgb(255,110,120)) }
            elevation=dp(18).toFloat()
        },LinearLayout.LayoutParams(dp(132),dp(132)).apply { bottomMargin=dp(28) })
        content.addView(TextView(this).apply { text="EGYSHOW"; textSize=34f; letterSpacing=.09f; typeface=android.graphics.Typeface.create("sans-serif-black",android.graphics.Typeface.BOLD); setTextColor(Color.WHITE); gravity=Gravity.CENTER })
        content.addView(TextView(this).apply { text="TV  •  LIVE ENTERTAINMENT"; textSize=10f; letterSpacing=.24f; setTextColor(Color.rgb(255,65,83)); gravity=Gravity.CENTER; setPadding(0,dp(7),0,dp(34)) })
        content.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate=true; indeterminateTintList=android.content.res.ColorStateList.valueOf(Color.rgb(238,35,55)) },LinearLayout.LayoutParams(dp(112),dp(3)))
        content.addView(TextView(this).apply { text=if(appLanguage=="ar") "جارٍ تجهيز تجربة المشاهدة…" else "PREPARING YOUR VIEWING EXPERIENCE"; textSize=9f; letterSpacing=.08f; setTextColor(Color.rgb(145,151,166)); gravity=Gravity.CENTER; setPadding(0,dp(16),0,0) })
        root.addView(content,FrameLayout.LayoutParams(-1,-1))
        setContentView(root)
        applyCairoFont(root)
    }

    private lateinit var mainRoot: View
    private var selectedGroup = tr("all")
    private var playerScreen = false
    private var isFullscreen = false

    private fun buildUi() {
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(Color.rgb(8,10,18),Color.rgb(13,17,28),Color.rgb(7,9,16)))
            layoutDirection=if(appLanguage=="ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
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
            text="EGYSHOW TV"
            textSize=21f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            letterSpacing=.06f
        })
        identity.addView(TextView(this).apply {
            text=tr("discover")
            textSize=9f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(238,67,83))
            letterSpacing=.12f
        })
        header.addView(identity,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(playerButton("🌐",false) { chooseLanguage() },LinearLayout.LayoutParams(dp(44),dp(44)).apply { marginEnd=dp(6) })
        header.addView(playerButton("⚙",false) { editSource() },LinearLayout.LayoutParams(dp(44),dp(44)))
        root.addView(header)

        // Keep the original top Adsterra banner exactly in its original position.
        root.addView(adWebView("""<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#0a0e16;text-align:center"><script>var atOptions={ 'key':'e221bdfd44d439c4b0cd8a3d93745882','format':'iframe','height':60,'width':468,'params':{} };</script><script data-cfasync="false" src="https://bancadeltempoidea.org/22/e221bdfd44d439c4b0cd8a3d93745882"></script></body></html>""",60),LinearLayout.LayoutParams(-1,dp(60)).apply { bottomMargin=dp(14) })

        root.addView(TextView(this).apply {
            text=tr("explore")
            textSize=23f
            typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0,dp(2),0,dp(3))
        })
        root.addView(TextView(this).apply {
            text=tr("discover")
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
            setPadding(dp(12),0,dp(12),0)
        }
        filter.visibility=View.GONE
        val categoryScroll=HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false; clipToPadding=false; setPadding(0,0,0,dp(4)) }
        categoryStrip=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        categoryScroll.addView(categoryStrip,android.view.ViewGroup.LayoutParams(-2,dp(44)))
        root.addView(categoryScroll,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(8) })

        status=TextView(this).apply {
            setTextColor(Color.rgb(153,169,191))
            text=tr("loading")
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



        val nav=LinearLayout(this).apply {
            gravity=Gravity.CENTER
            setPadding(0,dp(8),0,0)
        }
        nav.addView(playerButton("⌂  "+tr("home"),true) { selectedGroup=tr("all"); if(::filter.isInitialized && filter.adapter!=null) filter.setSelection(0); refreshList() },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        nav.addView(playerButton("★  "+tr("favorites"),false) {
            val index=(0 until (filter.adapter?.count ?: 0)).firstOrNull { filter.adapter.getItem(it).toString()=="★ "+tr("favorites") } ?: -1
            if(index>=0) filter.setSelection(index)
        },LinearLayout.LayoutParams(0,dp(42),1f).apply { marginEnd=dp(6) })
        nav.addView(playerButton(tr("settings"),false) { editSource() },LinearLayout.LayoutParams(0,dp(42),1f))
        root.addView(nav)

        mainRoot=root
        setContentView(mainRoot)
        applyCairoFont(mainRoot)
        renderCategoryChips()
        search.addTextChangedListener(SimpleWatcher { refreshList() })
        filter.onItemSelectedListener=object: android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p:android.widget.AdapterView<*>?) {}
            override fun onItemSelected(p:android.widget.AdapterView<*>?,v:View?,pos:Int,id:Long) {
                selectedGroup=filter.selectedItem?.toString() ?: tr("all")
                if(::categoryStrip.isInitialized) renderCategoryChips()
                refreshList()
            }
        }
        list.setOnItemClickListener { _,_,position,_ ->
            val adIndex=4
            if(position==adIndex) return@setOnItemClickListener
            val channelIndex=if(position>adIndex) position-1 else position
            if(channelIndex in shown.indices) { val ch=shown[channelIndex]; current=channels.indexOf(ch); play(ch) }
        }
        list.setOnItemLongClickListener { _,_,position,_ ->
            if(shown.size>4 && position==4) return@setOnItemLongClickListener true
            val channelIndex=if(shown.size>4 && position>4) position-1 else position
            if(channelIndex !in shown.indices) return@setOnItemLongClickListener true
            val ch=shown[channelIndex]
            if(!favorites.add(ch.url)) favorites.remove(ch.url)
            getSharedPreferences("iptv",0).edit().putStringSet("favorites",favorites).apply()
            refreshList()
            Toast.makeText(this,if(favorites.contains(ch.url)) tr("fav_add") else tr("fav_remove"),Toast.LENGTH_SHORT).show()
            true
        }
    }

    private var playerVideoFrame: FrameLayout? = null
    private var playerHeader: View? = null
    private var playerInfo: View? = null
    private var playerControls: View? = null
    private var playerOptions: View? = null
    private var playerVideoHeight = 0

    private var playerSeekBar: SeekBar? = null
    private var playerTimeLabel: TextView? = null
    private val playerUiHandler = Handler(Looper.getMainLooper())
    private var playerProgressRunnable: Runnable? = null
    private var playerLoadingOverlay: View? = null

    private var playerControlsHandler=Handler(Looper.getMainLooper())
    private var hidePlayerControlsTask:Runnable?=null
    private var playerControlsVisible=true
    private var playerRoot:FrameLayout?=null
    private var playPauseControlText:TextView?=null

    private fun showPlayerScreen(channel:Channel) {
        playerScreen=true; isFullscreen=true; playerControlsVisible=true
        window.decorView.systemUiVisibility=(View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        val root=FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerRoot=root
        videoLayout=VLCVideoLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerVideoFrame=FrameLayout(this).apply { setBackgroundColor(Color.BLACK); addView(videoLayout,FrameLayout.LayoutParams(-1,-1)) }
        root.addView(playerVideoFrame,FrameLayout.LayoutParams(-1,-1))

        // Subtle EGYSHOW LIVE watermark blended over the live picture.
        val watermark=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER
            alpha=0.23f
            isClickable=false
            isFocusable=false
            setPadding(dp(14),dp(7),dp(14),dp(7))
            background=GradientDrawable().apply { setColor(0x33000000); cornerRadius=dp(10).toFloat(); setStroke(dp(1),0x22FFFFFF) }
            addView(TextView(this@MainActivity).apply {
                text="EGYSHOW"
                textSize=19f
                letterSpacing=0.12f
                typeface=android.graphics.Typeface.create("sans-serif-black",1)
                setTextColor(Color.WHITE)
            })
            addView(TextView(this@MainActivity).apply {
                text=" LIVE"
                textSize=11f
                letterSpacing=0.10f
                typeface=android.graphics.Typeface.create("sans-serif-black",1)
                setTextColor(Color.rgb(255,55,75))
                setPadding(dp(5),dp(3),0,0)
            })
        }
        root.addView(watermark,FrameLayout.LayoutParams(-2,-2,Gravity.CENTER))

        val loading=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; background=rounded(0xB8000000.toInt(),20); setPadding(dp(24),dp(20),dp(24),dp(20)) }
        loading.addView(ProgressBar(this).apply { indeterminateTintList=android.content.res.ColorStateList.valueOf(Color.rgb(238,35,55)) },LinearLayout.LayoutParams(dp(38),dp(38)).apply { gravity=Gravity.CENTER })
        loading.addView(TextView(this).apply { text=if(appLanguage=="ar") "جارٍ الاتصال بالبث…" else "CONNECTING TO STREAM…"; textSize=11f; setTextColor(Color.WHITE); gravity=Gravity.CENTER; setPadding(0,dp(12),0,0); typeface=android.graphics.Typeface.create("sans-serif-medium",0) })
        playerLoadingOverlay=loading
        root.addView(loading,FrameLayout.LayoutParams(-2,-2,Gravity.CENTER))

        playerAdContainer=FrameLayout(this).apply { background=rounded(0xF0101420.toInt(),16); visibility=View.GONE; elevation=dp(16).toFloat() }
        root.addView(playerAdContainer,FrameLayout.LayoutParams(-1,dp(72),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { leftMargin=dp(12); rightMargin=dp(12); bottomMargin=dp(116) })
        buildPlayerAd()

        // Premium floating top bar: channel identity and a single close action.
        val top=LinearLayout(this).apply {
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(14),dp(9),dp(10),dp(9))
            background=rounded(0xB8202430.toInt(),24)
            elevation=dp(10).toFloat()
        }
        val liveDot=TextView(this).apply { text="●"; textSize=12f; setTextColor(Color.rgb(255,55,72)); gravity=Gravity.CENTER }
        top.addView(liveDot,LinearLayout.LayoutParams(dp(22),dp(30)))
        val channelInfo=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(7),0,dp(8),0) }
        channelInfo.addView(TextView(this).apply { text=channel.name; textSize=14f; maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; typeface=android.graphics.Typeface.create("sans-serif-medium",1); setTextColor(Color.WHITE) })
        channelInfo.addView(TextView(this).apply { text=if(appLanguage=="ar") "بث مباشر" else "LIVE STREAM"; textSize=9f; letterSpacing=.12f; setTextColor(Color.rgb(255,90,105)) })
        top.addView(channelInfo,LinearLayout.LayoutParams(0,-2,1f))
        top.addView(playerIconButton("×","Close player") { closePlayer() },LinearLayout.LayoutParams(dp(40),dp(40)))
        val topWrap=FrameLayout(this)
        topWrap.addView(top,FrameLayout.LayoutParams(-1,-2))
        root.addView(topWrap,FrameLayout.LayoutParams(-1,-2,Gravity.TOP).apply { leftMargin=dp(14); rightMargin=dp(14); topMargin=dp(14) })
        playerHeader=topWrap

        // One unified YouTube-inspired floating control dock.
        val dock=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=GradientDrawable().apply { setColor(0xE8171B25.toInt()); cornerRadius=dp(24).toFloat(); setStroke(dp(1),0x35FFFFFF) }
            elevation=dp(18).toFloat()
            setPadding(dp(15),dp(12),dp(15),dp(11))
        }
        val timeline=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        playerTimeLabel=TextView(this).apply { text="LIVE"; textSize=10f; typeface=android.graphics.Typeface.create("sans-serif-medium",1); setTextColor(0xFFE7EAF0.toInt()); gravity=Gravity.CENTER; minWidth=dp(42) }
        timeline.addView(playerTimeLabel,LinearLayout.LayoutParams(dp(42),dp(25)))
        playerSeekBar=SeekBar(this).apply {
            max=1000
            progressTintList=android.content.res.ColorStateList.valueOf(Color.rgb(245,42,62))
            thumbTintList=android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList=android.content.res.ColorStateList.valueOf(0x55FFFFFF)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {}
                override fun onStartTrackingTouch(bar:SeekBar?) { revealPlayerControls() }
                override fun onStopTrackingTouch(bar:SeekBar?) { val len=player.length; if(len>0L && bar!=null) player.time=(len*bar.progress/1000).toLong(); scheduleHidePlayerControls() }
            })
        }
        timeline.addView(playerSeekBar,LinearLayout.LayoutParams(0,dp(28),1f))
        timeline.addView(TextView(this).apply { text="LIVE"; textSize=9f; setTextColor(0xFFADB4C2.toInt()); gravity=Gravity.CENTER; minWidth=dp(34) },LinearLayout.LayoutParams(dp(34),dp(25)))
        dock.addView(timeline,LinearLayout.LayoutParams(-1,dp(28)))

        val row=LinearLayout(this).apply { gravity=Gravity.CENTER; orientation=LinearLayout.HORIZONTAL; setPadding(0,dp(5),0,0) }
        row.addView(playerIconButton("⏮","Previous channel") { playRelative(-1); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        val playPauseControl=playerIconButton("Ⅱ","Pause or play") { if(player.isPlaying) { player.pause(); playPauseControlText?.text="▶" } else { player.play(); playPauseControlText?.text="Ⅱ" }; revealPlayerControls() }
        playPauseControlText=playPauseControl
        row.addView(playPauseControl,LinearLayout.LayoutParams(0,dp(50),1.2f))
        row.addView(playerIconButton("⏭","Next channel") { playRelative(1); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        row.addView(playerIconButton("▣","Picture size") { resizeVideo(); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        row.addView(playerIconButton("♫","Audio and subtitles") { showTrackOptions(); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        row.addView(playerIconButton("⚙","Player settings") { showPlayerSettings(); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        row.addView(playerIconButton("⛶","Fullscreen") { toggleFullscreen(); revealPlayerControls() },LinearLayout.LayoutParams(0,dp(50),0.9f))
        dock.addView(row)
        val dockWrap=FrameLayout(this)
        dockWrap.addView(dock,FrameLayout.LayoutParams(-1,-2))
        root.addView(dockWrap,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply { leftMargin=dp(14); rightMargin=dp(14); bottomMargin=dp(15) })
        playerControls=dockWrap
        root.setOnClickListener { if(playerControlsVisible) scheduleHidePlayerControls() else revealPlayerControls() }
        videoLayout.setOnClickListener { if(playerControlsVisible) hidePlayerControls() else revealPlayerControls() }
        setContentView(root)
        applyCairoFont(root)
        player.detachViews(); player.attachViews(videoLayout,null,false,false)
        player.setEventListener { event ->
            runOnUiThread {
                when(event.type) {
                    MediaPlayer.Event.Playing -> { playerLoadingOverlay?.visibility=View.GONE; playPauseControlText?.text="Ⅱ"; hidePlayerAd(); scheduleHidePlayerControls() }
                    MediaPlayer.Event.Paused -> { playPauseControlText?.text="▶"; revealPlayerControls(); showPlayerAd() }
                    MediaPlayer.Event.Buffering -> playerLoadingOverlay?.visibility=if(event.buffering<100f) View.VISIBLE else View.GONE
                    MediaPlayer.Event.EncounteredError -> {
                        playerLoadingOverlay?.visibility=View.VISIBLE
                        (playerLoadingOverlay as? ViewGroup)?.let { (it.getChildAt(1) as? TextView)?.text=if(appLanguage=="ar") "انقطع البث — جارٍ انتظار إعادة الاتصال" else "STREAM INTERRUPTED — RECONNECTING" }
                    }
                }
            }
        }
        startProgressUpdates()
        schedulePlayerAd()
    }

    private fun playerIconButton(glyph:String,label:String,action:()->Unit):TextView {
        return TextView(this).apply {
            text=glyph; contentDescription=label; textSize=if(glyph=="Ⅱ") 25f else 22f
            gravity=Gravity.CENTER; setTextColor(Color.WHITE)
            background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF),rounded(0x00111111,50),null)
            isClickable=true; isFocusable=true; setOnClickListener { action() }
        }
    }

    private fun hidePlayerControls() {
        playerControlsVisible=false
        playerControls?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction { playerControls?.visibility=View.GONE; playerHeader?.visibility=View.GONE }?.start()
    }
    private fun revealPlayerControls() {
        hidePlayerControlsTask?.let { playerControlsHandler.removeCallbacks(it) }
        playerControlsVisible=true
        playerControls?.visibility=View.VISIBLE; playerHeader?.visibility=View.VISIBLE
        playerControls?.animate()?.alpha(1f)?.setDuration(180)?.start()
        playerHeader?.animate()?.alpha(1f)?.setDuration(180)?.start()
        scheduleHidePlayerControls()
    }
    private fun scheduleHidePlayerControls() {
        hidePlayerControlsTask?.let { playerControlsHandler.removeCallbacks(it) }
        if(!playerScreen || !player.isPlaying) return
        hidePlayerControlsTask=Runnable { hidePlayerControls() }
        playerControlsHandler.postDelayed(hidePlayerControlsTask!!,4200)
    }

    private fun seekPlayer(delta:Long) {
        val length=player.length
        if(length<=0L) {
            Toast.makeText(this,"Seeking is not supported by this live stream",Toast.LENGTH_SHORT).show()
            return
        }
        player.time=(player.time+delta).coerceIn(0L,length)
    }

    private fun startProgressUpdates() {
        playerProgressRunnable?.let { playerUiHandler.removeCallbacks(it) }
        playerProgressRunnable=object:Runnable {
            override fun run() {
                val length=player.length
                if(length>0L) {
                    playerSeekBar?.isEnabled=true
                    if(playerSeekBar?.isPressed!=true) playerSeekBar?.progress=((player.time*1000)/length).toInt().coerceIn(0,1000)
                    val sec=(player.time/1000).coerceAtLeast(0)
                    playerTimeLabel?.text=String.format(Locale.ROOT,"%02d:%02d",sec/60,sec%60)
                } else {
                    playerSeekBar?.isEnabled=false
                    playerTimeLabel?.text="LIVE"
                }
                if(playerScreen) playerUiHandler.postDelayed(this,1000)
            }
        }
        playerUiHandler.post(playerProgressRunnable!!)
    }

    private fun showTrackOptions() {
        AlertDialog.Builder(this).setTitle(if(appLanguage=="ar") "الصوت والترجمة" else "Audio & subtitles")
            .setMessage(if(appLanguage=="ar") "تعتمد مسارات الصوت والترجمة على القناة." else "Available audio and subtitle tracks depend on the channel stream.")
            .setPositiveButton(tr("close"),null).show()
    }

    private fun showPlayerSettings() {
        val items=if(appLanguage=="ar") arrayOf("ملء الشاشة","تدوير أفقي","تدوير رأسي","ملاءمة الصورة","ملء الشاشة بدون قص","الحجم الأصلي","إعدادات قائمة القنوات")
            else arrayOf("Fullscreen","Landscape orientation","Portrait orientation","Fit video","Fill screen","Original size","Playlist settings")
        AlertDialog.Builder(this).setTitle(if(appLanguage=="ar") "إعدادات المشغّل" else "Player settings")
            .setItems(items) { _,which ->
                when(which) {
                    0 -> if(!isFullscreen) toggleFullscreen()
                    1 -> requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    2 -> requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    3 -> { videoResizeMode=0; videoLayout.scaleX=1f; videoLayout.scaleY=1f }
                    4 -> { videoResizeMode=1; videoLayout.scaleX=1.06f; videoLayout.scaleY=1.06f }
                    5 -> { videoResizeMode=2; videoLayout.scaleX=1f; videoLayout.scaleY=1f }
                    6 -> editSource()
                }
            }.show()
    }

    private var videoResizeMode=0
    private fun resizeVideo() {
        videoResizeMode=(videoResizeMode+1)%3
        val scale=if(videoResizeMode==1) 1.04f else 1f
        videoLayout.scaleX=scale
        videoLayout.scaleY=scale
        Toast.makeText(this,when(videoResizeMode) { 0->"Fit"; 1->"Fill"; else->"Original" },Toast.LENGTH_SHORT).show()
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
        playerScreen=false; isFullscreen=false; hidePlayerControlsTask?.let { playerControlsHandler.removeCallbacks(it) }; playerProgressRunnable?.let { playerUiHandler.removeCallbacks(it) }; playerProgressRunnable=null; playerLoadingOverlay=null; playerVideoFrame=null; playerRoot=null; playPauseControlText=null; playerHeader=null; playerInfo=null; playerControls=null; playerOptions=null; stopPlayerAdTimers(); playerAdWeb?.destroy(); playerAdWeb=null; playerAdContainer=null; window.decorView.systemUiVisibility=0
        requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setContentView(mainRoot); refreshList()
    }

    private fun toggleFullscreen() {
        isFullscreen=!isFullscreen
        window.decorView.systemUiVisibility=if(isFullscreen) (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) else 0
        if(isFullscreen) hidePlayerAd()
        revealPlayerControls()
    }
    private fun chooseLanguage() {
        val index=languages.indexOf(appLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle(if(appLanguage=="ar") "اختر اللغة" else "Choose language")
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
        if(player.isPlaying) return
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
            if(playerScreen && !isFullscreen && !player.isPlaying) showPlayerAd()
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
        status.text = tr("loading")
        Thread {
            try {
                val conn=URL(playlistUrl).openConnection() as HttpURLConnection
                conn.connectTimeout=15000; conn.readTimeout=25000; conn.setRequestProperty("User-Agent","EGYSHOW-IPTV/1.0")
                val text=conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }; conn.disconnect()
                openFileOutput("iptv_playlist_cache.m3u", MODE_PRIVATE).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                val parsed=parseM3u(text)
                runOnUiThread {
                    channels.clear(); channels.addAll(parsed)
                    val smartCategories=listOf("sports","entertainment","news","kids")
                    val availableCategories=smartCategories.filter { category -> channels.any { categoryFor(it.group)==category } }.map { categoryLabel(it) }
                    val rawGroups=channels.map { it.group.ifBlank { tr("other") } }.distinct().sorted()
                    val groups=listOf(tr("all"),"★ "+tr("favorites")) + availableCategories + rawGroups
                    filter.adapter=ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, groups)
                    selectedGroup=tr("all")
                    status.text="تم تحميل ${channels.size} قناة"
                    refreshList()
                }
            } catch(e:Exception) {
                val cached=try { openFileInput("iptv_playlist_cache.m3u").bufferedReader(Charsets.UTF_8).use { it.readText() } } catch(_:Exception) { "" }
                val parsed=if(cached.isNotBlank()) parseM3u(cached) else emptyList()
                runOnUiThread {
                    if(parsed.isNotEmpty()) {
                        channels.clear(); channels.addAll(parsed)
                        val cats=listOf("sports","entertainment","news","kids").filter { cat -> channels.any { categoryFor(it.group)==cat } }.map { categoryLabel(it) }
                        val groups=channels.map { it.group.ifBlank { tr("other") } }.distinct().sorted()
                        filter.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,listOf(tr("all"),"★ "+tr("favorites"))+cats+groups)
                        selectedGroup=tr("all")
                        renderCategoryChips()
                        status.text=if(appLanguage=="ar") "القائمة المحفوظة — ${channels.size} قناة" else "Saved playlist — ${channels.size} channels"
                        refreshList()
                    } else status.text=tr("load_error")+": ${e.message}"
                }
            }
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

    private fun categoryLabel(id:String):String {
        val labels=mapOf(
            "en" to listOf("⚽ Sports","🎬 Movies & Series","📰 News","🧒 Kids"),
            "ar" to listOf("⚽ الرياضة","🎬 الأفلام والمسلسلات","📰 الأخبار","🧒 الأطفال"),
            "fr" to listOf("⚽ Sports","🎬 Films et séries","📰 Actualités","🧒 Enfants"),
            "pt" to listOf("⚽ Esportes","🎬 Filmes e séries","📰 Notícias","🧒 Infantil"),
            "es" to listOf("⚽ Deportes","🎬 Cine y series","📰 Noticias","🧒 Infantil"),
            "de" to listOf("⚽ Sport","🎬 Filme & Serien","📰 Nachrichten","🧒 Kinder"),
            "it" to listOf("⚽ Sport","🎬 Film e serie","📰 Notizie","🧒 Bambini"),
            "tr" to listOf("⚽ Spor","🎬 Film ve Diziler","📰 Haberler","🧒 Çocuk"),
            "ru" to listOf("⚽ Спорт","🎬 Фильмы и сериалы","📰 Новости","🧒 Детские"),
            "hi" to listOf("⚽ खेल","🎬 फ़िल्में और सीरीज़","📰 समाचार","🧒 बच्चे"),
            "id" to listOf("⚽ Olahraga","🎬 Film & Serial","📰 Berita","🧒 Anak"),
            "zh" to listOf("⚽ 体育","🎬 电影和剧集","📰 新闻","🧒 儿童")
        )
        val index=when(id) { "sports"->0; "entertainment"->1; "news"->2; "kids"->3; else->-1 }
        return if(index<0) "" else labels[appLanguage]?.get(index) ?: labels["en"]!![index]
    }

    private fun categoryFor(group:String):String {
        val g=group.lowercase(Locale.ROOT)
        return when {
            listOf("sport","football","soccer","bein","ssc","رياض","مبار","كورة","كرة").any { g.contains(it) } -> "sports"
            listOf("movie","film","series","drama","cinema","مسلسل","أفلام","افلام","دراما","سينما").any { g.contains(it) } -> "entertainment"
            listOf("news","اخبار","أخبار").any { g.contains(it) } -> "news"
            listOf("kids","children","cartoon","طفل","أطفال","اطفال","كرتون").any { g.contains(it) } -> "kids"
            else -> ""
        }
    }

    private fun renderCategoryChips() {
        if(!::categoryStrip.isInitialized || filter.adapter==null) return
        categoryStrip.removeAllViews()
        for(i in 0 until filter.adapter.count) {
            val label=filter.adapter.getItem(i).toString()
            val active=label==selectedGroup
            val chip=TextView(this).apply {
                text=label; textSize=11f; typeface=android.graphics.Typeface.create("sans-serif-medium",1)
                setTextColor(if(active) Color.WHITE else Color.rgb(180,190,207)); gravity=Gravity.CENTER
                setPadding(dp(16),0,dp(16),0)
                background=GradientDrawable().apply { setColor(if(active) Color.rgb(190,28,49) else Color.rgb(23,31,46)); cornerRadius=dp(22).toFloat(); if(active) setStroke(dp(1),Color.rgb(244,75,91)) else setStroke(dp(1),Color.rgb(47,59,77)) }
                isClickable=true; isFocusable=true; setOnClickListener { filter.setSelection(i); selectedGroup=label; renderCategoryChips(); refreshList() }
            }
            categoryStrip.addView(chip,LinearLayout.LayoutParams(-2,dp(36)).apply { marginEnd=dp(8) })
        }
    }

    private fun cairoTypeface():android.graphics.Typeface = try { android.graphics.Typeface.createFromAsset(assets,"fonts/Cairo.ttf") } catch(_:Exception) { android.graphics.Typeface.create("sans-serif",0) }
    private fun applyCairoFont(view:View) {
        if(view is TextView) view.typeface=cairoTypeface()
        if(view is ViewGroup) for(i in 0 until view.childCount) applyCairoFont(view.getChildAt(i))
    }

    private fun refreshList() {
        if(!::list.isInitialized) return
        val q=search.text.toString().lowercase(Locale.ROOT)
        val selected=selectedGroup
        shown.clear()
        shown.addAll(channels.filter { ch ->
            val matchesQuery=ch.name.contains(q,true) || ch.group.contains(q,true)
            val matchesGroup=when(selected) {
                "★ "+tr("favorites") -> favorites.contains(ch.url)
                tr("all") -> true
                categoryLabel("sports"),categoryLabel("entertainment"),categoryLabel("news"),categoryLabel("kids") -> categoryLabel(categoryFor(ch.group))==selected
                else -> ch.group.ifBlank { tr("other") }==selected
            }
            matchesQuery && matchesGroup
        })
        list.adapter=object:BaseAdapter() {
            override fun getCount()=shown.size + if(shown.size>4) 1 else 0
            override fun getItem(position:Int)=shown[if(shown.size>4 && position>=4) position-1 else position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int, convertView:View?, parent:android.view.ViewGroup?):View {
                if(shown.size>4 && position==4) {
                    val promo=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; background=rounded(Color.rgb(25,29,42),16); setPadding(dp(5),dp(5),dp(5),dp(5)) }
                    promo.addView(TextView(this@MainActivity).apply { text=if(appLanguage=="ar") "إعلان مميز" else "FEATURED"; textSize=9f; setTextColor(Color.rgb(255,95,110)); setPadding(dp(5),0,0,dp(4)) })
                    promo.addView(adWebView("""<html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0;background:#191d2a;text-align:center"><script async fetchpriority="high" data-cfasync="false" src="https://bancadeltempoidea.org/21/f2d83af2e65a70897bc7682d2a8aa66e"></script><div id="container-f2d83af2e65a70897bc7682d2a8aa66e"></div></body></html>""",118),LinearLayout.LayoutParams(-1,dp(118)))
                    return promo
                }
                val channelIndex=if(shown.size>4 && position>4) position-1 else position
                val c=shown[channelIndex]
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
                    text=if(c.group.isBlank()) tr("live") else c.group; textSize=10f
                    setTextColor(Color.LTGRAY); gravity=Gravity.CENTER; maxLines=1
                })
                applyCairoFont(card)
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

    private fun openInEgyPlayer(c: Channel): Boolean {
        val uri = android.net.Uri.Builder()
            .scheme("egyplayer")
            .authority("play")
            .appendQueryParameter("url", c.url)
            .appendQueryParameter("title", c.name)
            .build()
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage("online.shortseris.shortseris_app")
        return try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun play(c:Channel) {
        if (openInEgyPlayer(c)) return
        try {
            if(!playerScreen) showPlayerScreen(c)
            player.stop()
            playerLoadingOverlay?.visibility=View.VISIBLE
            val media=Media(libVlc,android.net.Uri.parse(c.url)).apply {
                setHWDecoderEnabled(true,false)
                addOption(":network-caching=4500")
                addOption(":live-caching=4500")
                addOption(":http-reconnect")
                addOption(":clock-jitter=0")
                addOption(":clock-synchro=0")
            }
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
            addView(TextView(this@MainActivity).apply { text=tr("playlist_url") })
            addView(input)
            addView(TextView(this@MainActivity).apply { text=tr("ad_frequency"); setPadding(0,dp(12),0,dp(4)) })
            addView(interval)
        }
        AlertDialog.Builder(this).setTitle(tr("settings"))
            .setMessage(tr("playlist_url")+" • "+tr("ad_frequency"))
            .setView(panel)
            .setPositiveButton(tr("save")) { _,_ ->
                playlistUrl=input.text.toString().trim()
                adIntervalMinutes=if(interval.selectedItemPosition==1) 10 else 5
                getSharedPreferences("iptv",0).edit().putString("playlist",playlistUrl).putInt("ad_interval",adIntervalMinutes).apply()
                if(playerScreen) schedulePlayerAd()
                loadPlaylist()
            }.setNegativeButton(tr("cancel"),null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if(playerScreen) closePlayer() else super.onBackPressed() }

    override fun onDestroy() { hidePlayerControlsTask?.let { playerControlsHandler.removeCallbacks(it) }; stopPlayerAdTimers(); playerAdWeb?.destroy(); if(::player.isInitialized) { player.stop(); player.detachViews(); player.release() }; if(::libVlc.isInitialized) libVlc.release(); super.onDestroy() }
}

class SimpleWatcher(val changed:()->Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) { changed() }
    override fun afterTextChanged(s:android.text.Editable?) {}
}
