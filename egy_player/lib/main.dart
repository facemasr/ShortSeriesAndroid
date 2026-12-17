import 'dart:async';
import 'dart:convert';
import 'dart:io' show Platform;
import 'package:cronet_http/cronet_http.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:http/http.dart' as http;
import 'package:video_player/video_player.dart';
import 'player_ads.dart';
import 'player_search.dart';
import 'player_session.dart';
import 'local_media_resolver.dart';
import 'site_watch_view.dart';

const origin = 'https://egyshow.com';
const bridge = MethodChannel('com.egyshow.player/launch');
const red = Color(0xffe50914);
bool useArabic(String? saved, String deviceLanguage) =>
    saved == 'ar' || (saved != 'en' && deviceLanguage.toLowerCase() == 'ar');

final playerLocale = ValueNotifier<Locale>(const Locale('en'));

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  try{await initSession();}catch(e){debugPrint('EGYPLAYER session unavailable: $e');}
  final deviceLanguage = WidgetsBinding.instance.platformDispatcher.locale.languageCode;
  String? saved;
  try {
    saved = (await SharedPreferences.getInstance()).getString('player_language');
  } catch (_) {}
  playerLocale.value = Locale(useArabic(saved, deviceLanguage) ? 'ar' : 'en');
  runApp(ValueListenableBuilder<Locale>(
    valueListenable: playerLocale,
    builder: (context, locale, _) => MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'EGYPLAYER',
      locale: locale,
      supportedLocales: const [Locale('ar'), Locale('en')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      theme: ThemeData.dark(useMaterial3: true).copyWith(
        scaffoldBackgroundColor: const Color(0xff09090c),
        colorScheme: ColorScheme.fromSeed(seedColor: red, brightness: Brightness.dark).copyWith(primary: red, onPrimary: Colors.white, secondary: red, surface: const Color(0xff141418))),
      home: const PlayerScreen(),
    ),
  ));
}
Map<String,dynamic> object(dynamic v) => v is Map ? Map<String,dynamic>.from(v) : {};
class PlayTarget {
  const PlayTarget(this.type,this.id,this.ar,{this.reels=false,this.mediaId});
  final String type;
  final int id;
  final bool ar,reels;
  final int? mediaId;
  static PlayTarget? parse(String? input) {
    final u=Uri.tryParse(input??'');
    if(u==null||u.scheme!='egyplayer'||u.host!='play'||u.path.isNotEmpty||
      u.userInfo.isNotEmpty||u.hasFragment) return null;
    final type=u.queryParameters['type'];
    final id=int.tryParse(u.queryParameters['id']??'');
    if(!['movie','episode'].contains(type)||id==null||id<1) return null;
    final mediaId=int.tryParse(u.queryParameters['media_id']??'');
    return PlayTarget(type!,id,u.queryParameters['lang']!='en',reels:type=='episode'&&u.queryParameters['mode']=='reels',mediaId:mediaId!=null&&mediaId>0?mediaId:null);
  }
}
// HTTPS media and web pages or Android's permission-scoped content URIs.
Uri? parseDirectMedia(String? input) {
  final raw=(input??'').trim();
  final uri=Uri.tryParse(raw.startsWith('https://')?raw:'https://$raw');
  if(!raw.startsWith('https://')&&(raw.contains(':')||!raw.split('/').first.contains('.')))return null;
  if(uri==null||uri.scheme!='https'||uri.host.isEmpty||uri.userInfo.isNotEmpty||uri.host.contains('%')) return null;
  return uri.removeFragment();
}
Uri? parseLocalMedia(String? input) {
  final uri=Uri.tryParse(input??'');
  return uri!=null&&uri.scheme=='content'&&uri.host.isNotEmpty&&uri.userInfo.isEmpty?uri:null;
}
VideoFormat? formatFor(Uri uri) {
  final path=uri.path.toLowerCase();
  if(path.endsWith('.m3u8'))return VideoFormat.hls;
  if(path.endsWith('.mpd'))return VideoFormat.dash;
  return null; // let Media3 infer progressive media
}
class PlayerScreen extends StatefulWidget {
  const PlayerScreen({super.key});
  @override State<PlayerScreen> createState()=>_PlayerScreenState();
}
class _PlayerScreenState extends State<PlayerScreen> {
  final client=http.Client();
  http.Client? metadataClient;
  http.Client? createMetadataClient(){
    if(!Platform.isAndroid)return null;
    try{return CronetClient.defaultCronetEngine();}catch(_){return null;}
  }
  bool transientStatus(int code)=>const {408,500,502,503,504}.contains(code);
  Future<http.Response> getMetadata(Uri uri) async {
    const headers={'Accept':'application/json'};
    final primary=metadataClient;
    if(primary!=null){
      try{
        final response=await primary.get(uri,headers:headers).timeout(const Duration(seconds:12));
        if(!transientStatus(response.statusCode))return response;
      } on TimeoutException { /* fallback for read-only metadata */ }
      on http.ClientException { /* fallback with normal TLS validation */ }
      on Exception { /* platform transport may be unavailable */ }
      if(!mounted)throw StateError('player closed');
    }
    return client.get(uri,headers:headers).timeout(const Duration(seconds:20));
  }
  final ads=PlayerAds();
  void onAdChanged(){if(mounted)setState((){});}
  PlayTarget? target;
  PlayTarget? siteTarget;
  int? siteMediaId;
  bool siteLoading=false;
  Uri? externalMedia;
  String externalName='';
  VideoPlayerController? video;
  List<Map<String,dynamic>> sources=[];
  int generation=0,index=-1;
  bool automaticServers=true;
  final Set<int> failedServers={};
  Duration pendingResume=Duration.zero;
  String serverName(int i)=>t('سيرفر ${i+1}','Server ${i+1}');
  Future<void> chooseServer() async {
    if(target==null||sources.isEmpty||busy)return;
    final current=target;
    final selected=await showModalBottomSheet<int>(context:context,isScrollControlled:true,builder:(ctx)=>SafeArea(child:FractionallySizedBox(heightFactor:0.65,child:Column(children:[
      Padding(padding:const EdgeInsets.all(16),child:Text(t('اختيار سيرفر المشاهدة','Choose playback server'),style:Theme.of(ctx).textTheme.titleLarge)),
      Expanded(child:ListView.builder(itemCount:sources.length,itemBuilder:(ctx,i)=>ListTile(
        leading:Icon(i==index&&video?.value.isInitialized==true&&!failedServers.contains(i)?Icons.check_circle:failedServers.contains(i)?Icons.error_outline:Icons.dns_outlined,color:failedServers.contains(i)?Colors.orangeAccent:i==index?red:null),
        title:Text(serverFormats.containsKey(i)?'${serverName(i)} · ${serverFormats[i]}':serverName(i)),subtitle:failedServers.contains(i)?Text(t('لم ينجح آخر اتصال، اضغط لإعادة المحاولة','Last attempt failed — tap to retry')):i==index&&video?.value.isInitialized==true?Text(t('السيرفر الحالي','Current server')):null,
        onTap:()=>Navigator.pop(ctx,i)))),
    ]))));
    if(!mounted||target!=current||selected==null||busy)return;
    await switchServer(selected);
  }
  Future<void> switchServer(int i) async {
    if(busy||i<0||i>=sources.length)return;
    if(i==index&&video?.value.isInitialized==true&&video?.value.hasError!=true)return;
    recoveryAttempts=0;
    await select(i);
  }
  List<Map<String,dynamic>> episodes=[];
  bool reelsMode=false;
  int? episodeMediaId;
  bool episodesLoading=false,episodePickerOpen=false;
  final Map<int,String> serverFormats={};
  String formatName(VideoFormat f)=>switch(f){VideoFormat.hls=>'HLS',VideoFormat.dash=>'DASH',VideoFormat.other=>t('فيديو مباشر','Direct video'),_=>t('تلقائي','Auto')};
  Future<void> loadEpisodes(PlayTarget current,int mediaId,{bool enterReels=false}) async {
    if(!mounted||target!=current||mediaId<1)return;
    setState((){episodeMediaId=mediaId;episodesLoading=true;});
    try{
      final detail=await request('/api/v1/mobile/guest/media/$mediaId');
      if(!mounted||target!=current)return;
      final media=object(detail['media']);
      setState((){episodes=normalizedEpisodes(media['episodes']);reelsMode=media['media_type']=='short_series'||current.reels;if(reelsMode&&enterReels)full=true;});
      if(reelActive&&enterReels){try{await SystemChrome.setPreferredOrientations([DeviceOrientation.portraitUp]);if(mounted&&target==current&&reelActive)await SystemChrome.setEnabledSystemUIMode(SystemUiMode.immersiveSticky);}catch(_){}}
    }catch(_){}finally{if(mounted&&target==current)setState(()=>episodesLoading=false);}
  }
  bool get reelActive=>reelsMode&&full;
  int episodeNumber(dynamic value)=>int.tryParse(value.toString())??0;
  String episodeLabel(Map<String,dynamic> e,int i){final number=episodeNumber(e['episode_number']);final season=episodeNumber(e['season_number']);final label=t('الحلقة ${number>0?number:i+1}','Episode ${number>0?number:i+1}');return season>0&&!reelsMode?t('الموسم $season · $label','Season $season · $label'):label;}
  String get currentEpisodeLabel=>episodeIndex>=0?episodeLabel(episodes[episodeIndex],episodeIndex):t('الحلقات','Episodes');
  String episodeLink(int id)=>Uri(scheme:'egyplayer',host:'play',queryParameters:{'type':'episode','id':'$id','lang':ar?'ar':'en',if(reelsMode)'mode':'reels'}).toString();
  Future<void> openEpisode(int i) async {
    if(!mounted||busy||i<0||i>=episodes.length||i==episodeIndex)return;
    final id=episodeNumber(episodes[i]['id']);if(id<1)return;
    cancelNextEpisode();
    await openTarget(episodeLink(id),fromEpisode:true);
  }
  List<Map<String,dynamic>> normalizedEpisodes(dynamic raw){
    if(raw is! List)return [];
    final seen=<int>{};final list=raw.map(object).where((e){final id=episodeNumber(e['id']);return id>0&&seen.add(id);}).toList();
    list.sort((a,b){final season=episodeNumber(a['season_number']).compareTo(episodeNumber(b['season_number']));if(season!=0)return season;final ep=episodeNumber(a['episode_number']).compareTo(episodeNumber(b['episode_number']));return ep!=0?ep:episodeNumber(a['id']).compareTo(episodeNumber(b['id']));});
    return list;
  }
  bool autoNext=true, episodeTransition=false;
  Timer? nextEpisodeTimer;
  int nextEpisodeSeconds=0;
  double swipeDistance=0;
  void cancelNextEpisode({bool refresh=true}){
    nextEpisodeTimer?.cancel();nextEpisodeTimer=null;
    if(refresh&&mounted){setState(()=>nextEpisodeSeconds=0);}else{nextEpisodeSeconds=0;}
  }
  int get episodeIndex=>episodes.indexWhere((e)=>episodeNumber(e['id'])==target?.id);
  void goEpisode(int offset){if(episodeIndex<0)return;unawaited(openEpisode(episodeIndex+offset));}
  void episodeEnded(){
    if(!mounted||episodePickerOpen||episodeTransition||!autoNext||episodeIndex<0||episodeIndex+1>=episodes.length||video?.value.isCompleted!=true)return;
    episodeTransition=true;
    final completed=video, op=generation;
    WidgetsBinding.instance.addPostFrameCallback((_){
      if(!mounted||generation!=op||video!=completed||video?.value.isCompleted!=true||!autoNext||episodePickerOpen)return;
      if(reelActive){goEpisode(1);return;}
      setState(()=>nextEpisodeSeconds=5);
      nextEpisodeTimer=Timer.periodic(const Duration(seconds:1),(timer){
        if(!mounted||generation!=op||video!=completed||video?.value.isCompleted!=true||!autoNext||episodePickerOpen){cancelNextEpisode();return;}
        if(nextEpisodeSeconds<=1){goEpisode(1);}else{setState(()=>nextEpisodeSeconds--);}
      });
    });
  }
  bool get ar => playerLocale.value.languageCode == 'ar';
  bool busy=false,full=false,locked=false,controls=true;
  double speed=1, volume=1;
  double? scrubPosition;
  VideoPlayerController? scrubController;
  bool fillVideo=false;
  double tapX=0, tapWidth=1;
  Future<void> restorePlayerPreferences() async {
    try {
      final p=await SharedPreferences.getInstance();
      if(!mounted)return;
      setState((){autoNext=p.getBool('player_auto_next')??true;automaticServers=p.getBool('player_auto_servers')??true;});
    }catch(_){}
  }
  void changeAutoNext(bool value){
    setState(()=>autoNext=value);
    if(!value)cancelNextEpisode();
    unawaited(SharedPreferences.getInstance().then((p)=>p.setBool('player_auto_next',value)).then<void>((_){}).catchError((Object _){}));
  }
  void changeAutomaticServers(bool value){
    setState(()=>automaticServers=value);
    unawaited(SharedPreferences.getInstance().then((p)=>p.setBool('player_auto_servers',value)).then<void>((_){}).catchError((Object _){}));
  }
  Future<void> chooseSpeed() async {
    final values=[0.5,0.75,1.0,1.25,1.5,2.0];
    final selected=await showModalBottomSheet<double>(context:context,builder:(ctx)=>SafeArea(child:ListView(shrinkWrap:true,children:[
      Padding(padding:const EdgeInsets.all(16),child:Text(t('سرعة التشغيل','Playback speed'),style:Theme.of(ctx).textTheme.titleLarge)),
      for(final value in values) ListTile(title:Text('${value}x'),trailing:value==speed?const Icon(Icons.check,color:red):null,onTap:()=>Navigator.pop(ctx,value)),
    ])));
    if(selected==null||!mounted)return;
    setState(()=>speed=selected);
    await video?.setPlaybackSpeed(selected);
    if(mounted)showControls();
  }
  Future<void> chooseVolume() async {
    await showModalBottomSheet<void>(context:context,builder:(ctx)=>SafeArea(child:StatefulBuilder(builder:(ctx,refresh)=>Padding(padding:const EdgeInsets.all(20),child:Column(mainAxisSize:MainAxisSize.min,children:[
      Text(t('مستوى الصوت','Volume'),style:Theme.of(ctx).textTheme.titleLarge),
      Row(children:[IconButton(tooltip:t('كتم الصوت','Mute'),onPressed:(){refresh(()=>volume=0);unawaited(video?.setVolume(0));},icon:const Icon(Icons.volume_off)),Expanded(child:Slider(value:volume,onChanged:(value){refresh(()=>volume=value);unawaited(video?.setVolume(value));})),Text('${(volume*100).round()}%')]),
    ])))));
    if(mounted)showControls();
  }
  Future<void> chooseEpisode() async {
    if(episodes.isEmpty||episodePickerOpen||busy)return;
    final current=target;
    final list=List<Map<String,dynamic>>.of(episodes);
    final seasons=list.map((e)=>episodeNumber(e['season_number'])).toSet().toList()..sort();
    int season=episodeIndex>=0?episodeNumber(episodes[episodeIndex]['season_number']):seasons.first;
    episodePickerOpen=true;
    cancelNextEpisode();
    int? selected;
    try{
      selected=await showModalBottomSheet<int>(context:context,isScrollControlled:true,builder:(ctx)=>SafeArea(child:FractionallySizedBox(heightFactor:0.82,child:StatefulBuilder(builder:(ctx,refresh){
        final indexes=[for(int i=0;i<list.length;i++)if(episodeNumber(list[i]['season_number'])==season)i];
        return Column(children:[
          ListTile(title:Text(t('جميع الحلقات','All episodes'),style:Theme.of(ctx).textTheme.titleLarge),subtitle:Text('$currentEpisodeLabel · ${list.length}'),trailing:IconButton(onPressed:()=>Navigator.pop(ctx),icon:const Icon(Icons.close))),
          if(seasons.length>1)Padding(padding:const EdgeInsets.symmetric(horizontal:16),child:DropdownButton<int>(isExpanded:true,value:season,items:[for(final value in seasons)DropdownMenuItem(value:value,child:Text(t('الموسم $value','Season $value')))],onChanged:(value){if(value!=null)refresh(()=>season=value);})),
          Expanded(child:GridView.builder(padding:const EdgeInsets.all(16),gridDelegate:const SliverGridDelegateWithMaxCrossAxisExtent(maxCrossAxisExtent:76,mainAxisExtent:54,crossAxisSpacing:8,mainAxisSpacing:8),itemCount:indexes.length,itemBuilder:(ctx,k){
            final i=indexes[k], e=list[i];final active=episodeNumber(e['id'])==current?.id;
            return OutlinedButton(style:OutlinedButton.styleFrom(padding:EdgeInsets.zero,backgroundColor:active?red:null,foregroundColor:active?Colors.white:null),onPressed:()=>Navigator.pop(ctx,i),child:Text('${episodeNumber(e['episode_number'])>0?episodeNumber(e['episode_number']):i+1}',style:const TextStyle(fontWeight:FontWeight.bold)));
          })),
        ]);
      }))));
    }finally{episodePickerOpen=false;}
    if(!mounted||selected==null||target!=current||busy)return;
    final id=episodeNumber(list[selected]['id']);
    if(id==current?.id)return;
    await openEpisode(episodes.indexWhere((e)=>episodeNumber(e['id'])==id));
  }
  Widget episodeStrip({bool compact=false}){
    final active=episodeIndex;
    if(episodes.isEmpty)return episodesLoading?const LinearProgressIndicator(minHeight:2):const SizedBox.shrink();
    final start=(active<0?0:active-2).clamp(0,episodes.length-1).toInt();
    final end=(start+6).clamp(0,episodes.length).toInt();
    return Material(color:compact?const Color(0xdd101014):Colors.transparent,borderRadius:BorderRadius.circular(12),child:Padding(padding:const EdgeInsets.symmetric(horizontal:8,vertical:6),child:Row(children:[
      Expanded(child:SingleChildScrollView(scrollDirection:Axis.horizontal,child:Row(children:[for(int i=start;i<end;i++) Padding(padding:const EdgeInsets.symmetric(horizontal:3),child:ChoiceChip(
        label:Text('${episodeNumber(episodes[i]['episode_number'])>0?episodeNumber(episodes[i]['episode_number']):i+1}'),selected:i==active,onSelected:busy?null:(_)=>unawaited(openEpisode(i)),
      ))]))),
      IconButton(tooltip:t('جميع الحلقات','All episodes'),onPressed:busy?null:chooseEpisode,icon:const Icon(Icons.grid_view)),
    ])));
  }
  Future<void> syncFullscreenOrientation() async {
    if(!full||!mounted)return;
    final ratio=reelActive?9/16:(video?.value.aspectRatio??16/9);
    try{await SystemChrome.setPreferredOrientations(ratio<1?[DeviceOrientation.portraitUp]:[DeviceOrientation.landscapeLeft,DeviceOrientation.landscapeRight]);}catch(_){}
  }
  String titleAr='', titleEn='';
  String errorAr='', errorEn='';
  String get title => (ar ? titleAr : titleEn).isNotEmpty
      ? (ar ? titleAr : titleEn)
      : ((ar ? titleEn : titleAr).isNotEmpty ? (ar ? titleEn : titleAr) : 'EGYPLAYER');
  String get error => ar ? errorAr : errorEn;
  void clearError(){errorAr='';errorEn='';}
  void setError(String a,String e){errorAr=a;errorEn=e;}
  void setTitles(String a,String e){titleAr=a;titleEn=e;}
  Future<void> chooseLanguage() async {
    final choice=await showDialog<String>(context:context,builder:(ctx)=>SimpleDialog(
      title:Text(t('اللغة','Language')),
      children:[
        SimpleDialogOption(onPressed:()=>Navigator.pop(ctx,'ar'),child:const Text('العربية')),
        SimpleDialogOption(onPressed:()=>Navigator.pop(ctx,'en'),child:const Text('English')),
      ],
    ));
    if(choice==null||!mounted)return;
    setState(()=>playerLocale.value=Locale(choice));
    try{await (await SharedPreferences.getInstance()).setString('player_language',choice);}catch(_){}
  }
  Timer? hideTimer, progressTimer;
  int recoveryAttempts=0;
  bool recovering=false;
  void recoverPlayback(VideoPlayerController controller){
    if(!mounted||busy||recovering||video!=controller||!controller.value.hasError||recoveryAttempts>=2||(target!=null&&!automaticServers))return;
    recovering=true;recoveryAttempts++;
    final op=generation;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      try {if(mounted&&generation==op&&video==controller){await saveProgress();if(mounted&&generation==op)await retryCurrent();}} finally {recovering=false;}
    });
  }
  String? get progressKey => target==null?null:'resume_${target!.type}_${target!.id}';
  Future<void> saveProgress() async {final key=progressKey;final v=video?.value;if(key==null||v==null||!v.isInitialized)return;try{final p=await SharedPreferences.getInstance();if(v.isCompleted){await p.remove(key);}else if(v.position.inSeconds>=5){await p.setInt(key,v.position.inMilliseconds);}}catch(_){}}
  Future<Duration> savedProgress() async {final key=progressKey;if(key==null)return Duration.zero;try{return Duration(milliseconds:(await SharedPreferences.getInstance()).getInt(key)??0);}catch(_){return Duration.zero;}}
  String t(String a,String e)=>ar?a:e;
  @override void initState(){
    super.initState();
    metadataClient=createMetadataClient();
    unawaited(restorePlayerPreferences());
    progressTimer=Timer.periodic(const Duration(seconds:5),(_)=>unawaited(saveProgress()));
    ads.addListener(onAdChanged);
    WidgetsBinding.instance.addPostFrameCallback((_) {if(mounted)unawaited(ads.prepare());});
    bridge.setMethodCallHandler((call) async {
      if(call.method=='open') await dispatch(call.arguments as String?);
    });
    unawaited(bridge.invokeMethod<String>('initialLink').then((link)=>dispatch(link,initial:true))
      .catchError((Object e){}));
  }
  Future<void> dispatch(String? input,{bool initial=false}) async {
    if(PlayTarget.parse(input)!=null){await openTarget(input,initial:initial);return;}
    final uri=parseLocalMedia(input)??parseDirectMedia(input);
    if(uri!=null){await playExternal(uri,initial:initial);return;}
    if(initial)unawaited(ads.finishStartup());
  }
  Future<void> pickLocal() async {
    try {
      final raw=await bridge.invokeMethod<String>('pickVideo');
      final uri=parseLocalMedia(raw);
      if(uri!=null&&mounted)await playExternal(uri);
    } catch(_){if(mounted)setState(()=>setError('تعذر فتح ملف الفيديو','Unable to open video file'));}
  }
  List<DeclaredVideoSource> links=[];
  int linkIndex=-1;
  Future<void> searchLibrary()async{
    final value=await Navigator.push<String>(context,MaterialPageRoute(builder:(_)=>PlayerSearch(
      ar:ar,lookup:(path)=>request(path),link:(s)=>s.contains(RegExp(r'\s'))?null:parseDirectMedia(s))));
    if(value!=null&&mounted)await dispatch(value);
  }
  Widget startPanel()=>Container(
    margin:const EdgeInsets.fromLTRB(16,20,16,4),
    padding:const EdgeInsets.symmetric(horizontal:20,vertical:28),
    decoration:BoxDecoration(borderRadius:BorderRadius.circular(28),
      gradient:const LinearGradient(begin:Alignment.topLeft,end:Alignment.bottomRight,colors:[Color(0xff41151d),Color(0xff18181f),Color(0xff111117)]),
      border:Border.all(color:Colors.white12)),
    child:Column(children:[
      ClipOval(child:Image.asset('assets/brand/logo-full.png',height:80,width:80)),
      const SizedBox(height:14),
      Text(t('فيديوهات الهاتف','On this device'),style:const TextStyle(fontWeight:FontWeight.w700,fontSize:23)),
      const SizedBox(height:20),
      SizedBox(width:double.infinity,child:FilledButton.icon(style:FilledButton.styleFrom(backgroundColor:red,foregroundColor:Colors.white,minimumSize:const Size(0,52)),onPressed:pickLocal,icon:const Icon(Icons.folder_open_rounded),label:Text(t('اختيار فيديو','Choose video')))),
    ]));
  Future<void> enterLink() async {
    String input='';
    final result=await showDialog<String>(context:context,builder:(ctx)=>Directionality(
      textDirection:ar?TextDirection.rtl:TextDirection.ltr,child:AlertDialog(
      title:Text(t('تشغيل رابط فيديو','Play a video link')),
      content:Column(mainAxisSize:MainAxisSize.min,children:[
        TextField(autofocus:true,keyboardType:TextInputType.url,textDirection:TextDirection.ltr,
          autocorrect:false,enableSuggestions:false,
          decoration:const InputDecoration(hintText:'https://example.com/video.m3u8'),
          onChanged:(v)=>input=v,onSubmitted:(v)=>Navigator.pop(ctx,v)),
        const SizedBox(height:12),
        Text(t('الصق رابط يوتيوب أو صفحة فيديو أو بث مباشر.','Paste a YouTube link, video page or live stream.')),
      ]),
      actions:[TextButton(onPressed:()=>Navigator.pop(ctx),child:Text(t('إلغاء','Cancel'))),
        FilledButton(onPressed:()=>Navigator.pop(ctx,input),child:Text(t('تشغيل','Play')))],
    )));
    if(result==null||!mounted)return;
    final uri=parseDirectMedia(result);
    if(uri==null){setState(()=>setError('أدخل رابط HTTPS صالحًا','Enter a valid HTTPS URL'));return;}
    await playExternal(uri);
  }
  Future<void> playExternal(Uri uri,{bool initial=false,int? preferred}) async {
    if(!mounted)return;
    if(!initial)unawaited(ads.finishStartup());
    unawaited(saveProgress());
    final op=++generation;
    final old=video;video=null;
    final local=uri.scheme=='content';
    final position=preferred==null?Duration.zero:old?.value.position??Duration.zero;
    if(preferred==null){links=[];linkIndex=-1;}
    cancelNextEpisode(refresh:false);episodes=[];episodeMediaId=null;episodesLoading=false;serverFormats.clear();reelsMode=false;episodeTransition=false;recoveryAttempts=0;scrubPosition=null;scrubController=null;
    String name='';
    setState((){siteTarget=null;siteMediaId=null;siteLoading=false;target=null;externalMedia=uri;externalName=name;setTitles(local?'فيديو من الهاتف':'فيديو عبر الإنترنت',local?'Local video':'Network video');sources=[];index=-1;busy=true;clearError();locked=false;});
    session?.detach();
    await old?.dispose();
    VideoPlayerController? candidate;
    try{
      if(local){
        try{
          final display=await bridge.invokeMethod<String>('videoName',uri.toString());
          if(display!=null&&display.trim().isNotEmpty)name=display;
        }catch(_){}
      }
      if(!mounted||generation!=op)return;
      if(initial)ads.beginStartup();
      if(local){
        candidate=VideoPlayerController.contentUri(uri,videoPlayerOptions:VideoPlayerOptions(allowBackgroundPlayback:true),viewType:VideoViewType.platformView);
        await candidate.initialize().timeout(const Duration(seconds:25));
      }else{
        final inputs=preferred==null?await resolveVideo(client,uri).timeout(const Duration(seconds:35)):links;
        if(!mounted||op!=generation)return;
        links=inputs;
        if(inputs.isEmpty)throw const FormatException();
        name=youtubeId(uri)!=null?'YouTube':uri.host;
        final order=[if(preferred!=null)preferred,for(var i=0;i<inputs.length;i++)if(i!=preferred)i];
        for(final i in order.take(4)){
          final input=inputs[i];
          if(!mounted||generation!=op)return;
          final nextCandidate=VideoPlayerController.networkUrl(input.uri,formatHint:input.format,videoPlayerOptions:VideoPlayerOptions(allowBackgroundPlayback:true),viewType:VideoViewType.platformView);
          try{
            await nextCandidate.initialize().timeout(const Duration(seconds:25));
            if(position>Duration.zero&&position<nextCandidate.value.duration)await nextCandidate.seekTo(position);
            if(!mounted||op!=generation){await nextCandidate.dispose();return;}
            linkIndex=i;candidate=nextCandidate;break;
          }catch(_){await nextCandidate.dispose();}
        }
        if(candidate==null)throw StateError('No playable declared source');
      }
      if(!mounted||generation!=op){await candidate.dispose();return;}
      await candidate.setPlaybackSpeed(speed);
      await candidate.setVolume(volume);
      await ads.finishStartup();
      if(!mounted||generation!=op){await candidate.dispose();return;}
      session?.attach(candidate,name.isEmpty?title:name);
      await candidate.play();
      if(!mounted||generation!=op){await candidate.dispose();return;}
      setState((){video=candidate;if(name.isNotEmpty)setTitles(name,name);externalName=name;busy=false;});
      await syncFullscreenOrientation();
      if(mounted&&generation==op)showControls();
    }catch(e){
      if(generation==op)session?.detach();
        await candidate?.dispose();
      unawaited(ads.finishStartup());
      if(mounted&&generation==op)setState((){busy=false;if(e is FormatException){setError('لم نجد مصدر فيديو متاحًا في الصفحة. جرّب رابط الفيديو المباشر.','No playable source found. Try a direct video URL.');}else{setError('تعذر تشغيل الفيديو. تحقق من الرابط أو صيغة الملف.','Unable to play video. Check the URL or file format.');}});
    }
  }
  Future<void> retryCurrent() async {
    final uri=externalMedia;
    if(uri!=null){await playExternal(uri);return;}
    final current=target;
    if(current==null)return;
    if(sources.isNotEmpty){await select(index<0?0:index,automatic:automaticServers);return;}
    await openTarget(Uri(scheme:'egyplayer',host:'play',queryParameters:{
      'type':current.type,'id':current.id.toString(),'lang':ar?'ar':'en',if(reelsMode)'mode':'reels'}).toString(),fromEpisode:true);
  }
  Future<Map<String,dynamic>> request(String path,{Map<String,dynamic>? body}) async {
    final uri=Uri.parse(origin+path);
    // Keep lease issuance single-shot: never replay POST on transport failure.
    final response=body==null?await getMetadata(uri):await client.post(uri,
      headers:{'Accept':'application/json','Content-Type':'application/json'},body:jsonEncode(body))
      .timeout(const Duration(seconds:35));
    if(response.statusCode!=200)throw StateError('unavailable (${response.statusCode})');
    final data=object(jsonDecode(utf8.decode(response.bodyBytes)));
    if(data['ok']!=true)throw StateError('unavailable');
    return data;
  }
  Future<void> openTarget(String? input,{bool initial=false,bool fromEpisode=false}) async {
    final next=PlayTarget.parse(input);
    if(next==null||!mounted){if(initial)unawaited(ads.finishStartup());return;}
    if(!initial)unawaited(ads.finishStartup());
    final op=++generation;
    await saveProgress();
    if(!mounted||generation!=op)return;
    recoveryAttempts=0;
    final old=video;video=null;
    cancelNextEpisode(refresh:false);scrubPosition=null;scrubController=null;failedServers.clear();serverFormats.clear();pendingResume=Duration.zero;
    final keepQueue=fromEpisode&&next.type=='episode'&&episodes.any((e)=>episodeNumber(e['id'])==next.id);
    final enterReels=next.reels&&(!fromEpisode||full);
    setState((){siteTarget=null;siteMediaId=null;siteLoading=false;target=next;links=[];linkIndex=-1;if(!keepQueue){episodes=[];episodeMediaId=null;episodesLoading=false;}reelsMode=next.reels;if(enterReels)full=true;else if(!fromEpisode)full=false;episodeTransition=false;externalMedia=null;externalName='';if(!keepQueue)setTitles('','');sources=[];index=-1;busy=true;clearError();locked=false;controls=true;});
    if(enterReels){try{await SystemChrome.setPreferredOrientations([DeviceOrientation.portraitUp]);await SystemChrome.setEnabledSystemUIMode(SystemUiMode.immersiveSticky);}catch(_){}}
    session?.detach();
    await old?.dispose();
    try {
      final path='/api/v1/mobile/guest/player?type=${next.type}&id=${next.id}';
      final data=await request(path);
      if(!mounted||generation!=op)return;
      final items=(data['sources'] as List? ?? []).map(object).where((m)=>m['id'] is num).toList();
      setState((){setTitles((data['title_ar']??'').toString(),(data['title_en']??'').toString());sources=items;});
      final mediaId=episodeNumber(data['media_id']);
      if(next.type=='episode'&&mediaId>0&&(!keepQueue||episodeMediaId!=mediaId)){
        // Catalogue metadata is independent of the playback lease.
        // Load the published episode queue concurrently with stream initialization.
        unawaited(loadEpisodes(next,mediaId,enterReels:!fromEpisode));
      }
      if(!mounted||generation!=op)return;
      if(items.isEmpty){unawaited(ads.finishStartup());setState((){busy=false;setError('لا توجد سيرفرات مشاهدة متاحة','No available servers');});return;}
      if(initial)ads.beginStartup();
      await select(0,automatic:automaticServers);
    }catch(_){unawaited(ads.finishStartup());if(mounted&&generation==op)setState((){busy=false;setError('تعذر تحميل بيانات المشاهدة','Unable to load playback data');});}
  }
  void closeSite(){
    generation++;
    setState((){siteTarget=null;siteMediaId=null;siteLoading=false;clearError();});
    unawaited(SystemChrome.setPreferredOrientations([]));
    unawaited(SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge));
  }
  Widget siteScreen(){
    final current=siteTarget!,parent=siteMediaId;
    return Directionality(textDirection:current.ar?TextDirection.rtl:TextDirection.ltr,child:PopScope(
      canPop:false,onPopInvokedWithResult:(didPop,_){if(!didPop)closeSite();},
      child:Scaffold(body:parent!=null?SiteWatchView(key:ValueKey('${current.type}:${current.id}:$parent'),type:current.type,id:current.id,mediaId:parent,ar:current.ar,reels:current.reels,onClose:closeSite):
        SafeArea(child:Center(child:Column(mainAxisSize:MainAxisSize.min,children:[
          if(siteLoading)const CircularProgressIndicator(color:red) else Text(current.ar?'تعذر تحديد المسلسل. افتحه مجدداً من EGYSHOW.':'Could not identify series. Reopen it from EGYSHOW.'),
          TextButton(onPressed:closeSite,child:Text(current.ar?'إغلاق':'Close')),
        ])))),
    ));
  }
  Future<void> select(int next,{bool automatic=false}) async {
    final current=target;
    if(current==null||next<0||next>=sources.length)return;
    final op=++generation;
    final old=video;
    final resume=old?.value.isInitialized==true?old!.value.position:pendingResume>Duration.zero?pendingResume:await savedProgress();
    final wasPlaying=old?.value.isInitialized==true?(old!.value.isPlaying||old.value.hasError):true;
    if(!mounted||generation!=op)return;
    pendingResume=resume;
    video=null;
    cancelNextEpisode(refresh:false);episodeTransition=false;scrubPosition=null;scrubController=null;
    setState((){busy=true;index=next;clearError();controls=true;});
    session?.detach();
    await old?.dispose();
    final order=automatic?List<int>.generate(sources.length,(offset)=>(next+offset)%sources.length):[next];
    for(final i in order){
      if(!mounted||generation!=op)return;
      setState(()=>index=i);
      VideoPlayerController? candidate;
      try{
        final data=await request('/api/v1/mobile/guest/player/lease',body:{
          'type':current.type,'id':current.id,'source_id':sources[i]['id']});
        if(!mounted||generation!=op)return;
        final uri=Uri.parse(origin).resolve(data['playUrl']?.toString()??'');
        if(uri.scheme!='https'||uri.host.isEmpty||uri.userInfo.isNotEmpty||
          data['playUrl']==null)throw StateError('invalid stream');
        final format=switch(data['type']){'hls'=>VideoFormat.hls,'dash'=>VideoFormat.dash,'video'=>VideoFormat.other,_=>declaredFormat(uri,'')??(throw StateError('unsupported stream'))};
        // The approved stream is classified locally; do not consume the lease with a probe.
        if(mounted&&generation==op)setState(()=>serverFormats[i]=formatName(format));
        candidate=VideoPlayerController.networkUrl(uri,formatHint:format,videoPlayerOptions:VideoPlayerOptions(allowBackgroundPlayback:true),viewType:VideoViewType.platformView);
        await candidate.initialize().timeout(const Duration(seconds:25));
        if(!mounted||generation!=op){await candidate.dispose();return;}
        if(resume>Duration.zero&&resume<candidate.value.duration)await candidate.seekTo(resume);
        await candidate.setPlaybackSpeed(speed);
      await candidate.setVolume(volume);
        await ads.finishStartup();
        if(!mounted||generation!=op){await candidate.dispose();return;}
        session?.attach(candidate,title);
        if(wasPlaying||automatic)await candidate.play();
        if(!mounted||generation!=op){await candidate.dispose();return;}
        setState((){video=candidate;index=i;busy=false;failedServers.remove(i);pendingResume=Duration.zero;});
        await syncFullscreenOrientation();
        if(mounted&&generation==op)showControls();return;
      }catch(_){
        if(generation==op)session?.detach();
        await candidate?.dispose();
        if(!mounted||generation!=op)return;
        setState(()=>failedServers.add(i));
      }
    }
    await ads.finishStartup();
    if(mounted&&generation==op)setState((){busy=false;setError('تعذر تشغيل السيرفر. جرّب سيرفراً آخر.','Playback unavailable. Try another server.');});
  }
  void showControls(){
    if(!mounted)return;
    hideTimer?.cancel();
    setState(()=>controls=true);
    hideTimer=Timer(const Duration(seconds:5),(){
      if(mounted&&video?.value.isPlaying==true&&!locked)setState(()=>controls=false);
    });
  }
  Future<void> seek(int seconds) async {
    final v=video;if(v==null||!v.value.isInitialized)return;
    final position=(v.value.position.inMilliseconds+seconds*1000).clamp(0,v.value.duration.inMilliseconds).toInt();
    await v.seekTo(Duration(milliseconds:position));showControls();
  }
  Future<void> toggleFull() async {
    setState(()=>full=!full);
    await SystemChrome.setPreferredOrientations(full?(reelsMode||(video?.value.aspectRatio != null && video!.value.aspectRatio < 1) ? [DeviceOrientation.portraitUp] : [DeviceOrientation.landscapeLeft,DeviceOrientation.landscapeRight]):[]);
    await SystemChrome.setEnabledSystemUIMode(full?SystemUiMode.immersiveSticky:SystemUiMode.edgeToEdge);
  }
  String stamp(Duration d)=>'${d.inHours>0?'${d.inHours}:':''}${(d.inMinutes%60).toString().padLeft(2,'0')}:${(d.inSeconds%60).toString().padLeft(2,'0')}';
  @override void dispose(){
    ads.removeListener(onAdChanged);ads.dispose();
    unawaited(saveProgress());progressTimer?.cancel();nextEpisodeTimer?.cancel();generation++;hideTimer?.cancel();bridge.setMethodCallHandler(null);session?.detach();video?.dispose();metadataClient?.close();client.close();
    SystemChrome.setPreferredOrientations([]);SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);super.dispose();
  }
  Widget surface(){
    final v=video;
    if(v==null)return ColoredBox(color:Colors.black,child:Center(child:busy?
      Column(mainAxisSize:MainAxisSize.min,children:[const CircularProgressIndicator(color:red),if(target!=null&&index>=0)Padding(padding:const EdgeInsets.all(12),child:Text(t('جاري الاتصال بـ ${serverName(index)}','Connecting to ${serverName(index)}')))]):Column(mainAxisSize:MainAxisSize.min,children:[
        const Icon(Icons.play_circle_outline,size:58,color:red),
        if(error.isNotEmpty)Padding(padding:const EdgeInsets.all(16),child:Text(error,textAlign:TextAlign.center)),
        if((target!=null||externalMedia!=null)&&error.isNotEmpty)TextButton.icon(onPressed:retryCurrent,icon:const Icon(Icons.refresh),label:Text(t('إعادة المحاولة','Retry'))),
        if(target!=null&&sources.isNotEmpty)TextButton.icon(onPressed:chooseServer,icon:const Icon(Icons.dns_outlined),label:Text(t('تغيير السيرفر','Change server')))
      ])));
    return ValueListenableBuilder<VideoPlayerValue>(valueListenable:v,builder:(context,state,_){
      if(state.isCompleted)episodeEnded();
      if(!state.isCompleted&&nextEpisodeTimer==null&&episodeTransition)episodeTransition=false;
      if(state.hasError)recoverPlayback(v);
      final duration=state.duration.inMilliseconds;
      final position=(scrubController==v&&scrubPosition!=null?scrubPosition!:state.position.inMilliseconds.toDouble()).clamp(0.0,duration>0?duration.toDouble():0.0).toDouble();
      return LayoutBuilder(builder:(context,constraints)=>GestureDetector(onDoubleTapDown:(details){tapX=details.localPosition.dx;tapWidth=constraints.maxWidth;},onDoubleTap:(){if(!locked&&!state.hasError)unawaited(seek(tapX<tapWidth/2?-10:10));},
        onVerticalDragStart:full&&(reelsMode||state.aspectRatio<1)&&!locked&&episodeIndex>=0?(_)=>swipeDistance=0:null,
        onVerticalDragUpdate:full&&(reelsMode||state.aspectRatio<1)&&!locked&&episodeIndex>=0?(d)=>swipeDistance+=d.delta.dy:null,
        onVerticalDragEnd:full&&(reelsMode||state.aspectRatio<1)&&!locked&&episodeIndex>=0?(_){if(swipeDistance.abs()>60)goEpisode(swipeDistance<0?1:-1);swipeDistance=0;}:null,
        onTap:()=>locked?showControls():(controls?setState(()=>controls=false):showControls()),
        child:Stack(fit:StackFit.expand,children:[
          const ColoredBox(color:Colors.black),
          ClipRect(child:LayoutBuilder(builder:(context,space){final ratio=state.aspectRatio>0?state.aspectRatio:16/9;final boxRatio=space.maxWidth/space.maxHeight;final useWidth=fillVideo?boxRatio>ratio:boxRatio<ratio;final width=useWidth?space.maxWidth:space.maxHeight*ratio;final height=width/ratio;return Center(child:OverflowBox(minWidth:width,maxWidth:width,minHeight:height,maxHeight:height,child:VideoPlayer(v)));})),
          if(state.isBuffering)const Center(child:CircularProgressIndicator(color:red)),
          if(state.hasError)Center(child:Wrap(alignment:WrapAlignment.center,spacing:8,children:[FilledButton.icon(onPressed:recovering?null:(){recoveryAttempts=0;unawaited(retryCurrent());},icon:const Icon(Icons.refresh),label:Text(t('إعادة التشغيل','Retry playback'))),if(target!=null&&sources.isNotEmpty)OutlinedButton.icon(onPressed:busy?null:chooseServer,icon:const Icon(Icons.dns_outlined),label:Text(t('السيرفرات','Servers')))])),
          if(controls&&!state.hasError)DecoratedBox(decoration:const BoxDecoration(gradient:LinearGradient(begin:Alignment.topCenter,end:Alignment.bottomCenter,colors:[Color(0x66000000),Colors.transparent,Color(0xaa000000)])),child:SafeArea(child:Column(children:[
            Row(children:[
              IconButton(tooltip:locked?t('إلغاء القفل','Unlock'):t('قفل الشاشة','Lock controls'),onPressed:()=>setState(()=>locked=!locked),icon:Icon(locked?Icons.lock:Icons.lock_open)),
              const Spacer(),
              if(!reelActive&&!locked&&target!=null&&sources.isNotEmpty)IconButton(tooltip:t('السيرفرات','Servers'),onPressed:busy?null:chooseServer,icon:const Icon(Icons.dns_outlined)),
              if(!reelActive&&!locked&&episodes.isNotEmpty&&constraints.maxWidth>=340)IconButton(tooltip:t('جميع الحلقات','All episodes'),onPressed:busy?null:chooseEpisode,icon:const Icon(Icons.grid_view)),
              if(!reelActive&&!locked&&episodeIndex>0)IconButton(tooltip:t('الحلقة السابقة','Previous episode'),onPressed:()=>goEpisode(-1),icon:const Icon(Icons.skip_previous)),
              if(!reelActive&&!locked&&episodeIndex>=0&&episodeIndex+1<episodes.length)IconButton(tooltip:t('الحلقة التالية','Next episode'),onPressed:()=>goEpisode(1),icon:const Icon(Icons.skip_next)),
              if(!locked)IconButton(tooltip:full?t('الخروج من ملء الشاشة','Exit fullscreen'):t('ملء الشاشة','Fullscreen'),onPressed:toggleFull,icon:Icon(full?Icons.fullscreen_exit:Icons.fullscreen)),
            ]),
            if(!locked&&constraints.maxHeight>=260)SingleChildScrollView(scrollDirection:Axis.horizontal,child:Row(mainAxisAlignment:MainAxisAlignment.center,children:[
              IconButton(tooltip:t('سرعة التشغيل','Playback speed'),onPressed:chooseSpeed,icon:const Icon(Icons.speed)),
              IconButton(tooltip:t('الصوت','Volume'),onPressed:chooseVolume,icon:Icon(volume==0?Icons.volume_off:Icons.volume_up)),
              IconButton(tooltip:fillVideo?t('احتواء الفيديو','Fit video'):t('ملء المساحة','Fill video'),onPressed:(){setState(()=>fillVideo=!fillVideo);showControls();},icon:Icon(fillVideo?Icons.fit_screen:Icons.aspect_ratio)),
              if(!reelActive&&episodes.isNotEmpty)IconButton(tooltip:t('قائمة الحلقات','Episodes'),onPressed:chooseEpisode,icon:const Icon(Icons.playlist_play)),
            ])),
            const Spacer(),
            if(!locked)Row(mainAxisAlignment:MainAxisAlignment.center,children:[
              IconButton(tooltip:t('رجوع 10 ثوانٍ','Back 10 seconds'),iconSize:36,onPressed:()=>seek(-10),icon:const Icon(Icons.replay_10)),
              IconButton(tooltip:state.isPlaying?t('إيقاف مؤقت','Pause'):t('تشغيل','Play'),iconSize:56,onPressed:()async{state.isPlaying?await v.pause():await v.play();showControls();},icon:Icon(state.isPlaying?Icons.pause_circle_filled:Icons.play_circle_fill)),
              IconButton(tooltip:t('تقديم 10 ثوانٍ','Forward 10 seconds'),iconSize:36,onPressed:()=>seek(10),icon:const Icon(Icons.forward_10)),
            ]),
            const Spacer(),
            if(!locked&&duration>0)Slider(value:position,max:duration.toDouble(),activeColor:red,onChangeStart:(x){hideTimer?.cancel();setState((){scrubController=v;scrubPosition=x;});},onChanged:(x)=>setState(()=>scrubPosition=x),onChangeEnd:(x) async {setState((){scrubController=null;scrubPosition=null;});if(video==v)await v.seekTo(Duration(milliseconds:x.round()));if(mounted)showControls();}),
            if(!locked)Padding(padding:const EdgeInsets.fromLTRB(12,0,12,8),child:Row(children:[
              Text(stamp(Duration(milliseconds:position.round()))),const Spacer(),Text(stamp(state.duration)),
            ])),
          ]))),
          if(nextEpisodeSeconds>0&&!locked)Center(child:Card(color:const Color(0xee141418),child:Padding(padding:const EdgeInsets.all(12),child:Column(mainAxisSize:MainAxisSize.min,children:[Text(t('الحلقة التالية خلال $nextEpisodeSeconds ثوانٍ','Next episode in $nextEpisodeSeconds seconds')),Wrap(spacing:8,children:[TextButton(onPressed:()=>cancelNextEpisode(),child:Text(t('إلغاء','Cancel'))),FilledButton(onPressed:()=>goEpisode(1),child:Text(t('تشغيل الآن','Play now')))])])))),
        ])));
    });
  }
  Widget reelsSurface(){
    final canNavigate=!busy&&!locked&&episodeIndex>=0;
    return Stack(fit:StackFit.expand,children:[
      surface(),
      if(!locked&&!controls&&episodes.isNotEmpty)PositionedDirectional(start:8,end:8,bottom:8,child:SafeArea(child:episodeStrip(compact:true))),
      if(!locked&&(!controls||video==null))PositionedDirectional(top:12,start:12,end:64,child:SafeArea(child:IgnorePointer(child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
        Text(title,maxLines:2,overflow:TextOverflow.ellipsis,style:const TextStyle(fontSize:16,fontWeight:FontWeight.bold,shadows:[Shadow(color:Colors.black,blurRadius:8)])),
        if(episodeIndex>=0)Text('$currentEpisodeLabel · ${episodeIndex+1}/${episodes.length}',style:const TextStyle(shadows:[Shadow(color:Colors.black,blurRadius:8)])),
      ])))),
      if(!locked)PositionedDirectional(end:6,bottom:84,child:SafeArea(child:Column(mainAxisSize:MainAxisSize.min,children:[
        reelButton(Icons.keyboard_arrow_up,t('التالية','Next'),canNavigate&&episodeIndex+1<episodes.length?()=>goEpisode(1):null),
        reelButton(Icons.keyboard_arrow_down,t('السابقة','Previous'),canNavigate&&episodeIndex>0?()=>goEpisode(-1):null),
        reelButton(Icons.playlist_play,t('الحلقات','Episodes'),canNavigate?chooseEpisode:null),
        reelButton(Icons.dns_outlined,t('السيرفرات','Servers'),!busy&&sources.isNotEmpty?chooseServer:null),
        reelButton(autoNext?Icons.play_circle_filled:Icons.pause_circle_outline,t('تلقائي','Auto next'),()=>changeAutoNext(!autoNext)),
        if(video==null)reelButton(Icons.fullscreen_exit,t('خروج','Exit'),toggleFull),
      ]))),
    ]);
  }
  Widget reelButton(IconData icon,String label,VoidCallback? action)=>Padding(padding:const EdgeInsets.symmetric(vertical:3),child:Column(mainAxisSize:MainAxisSize.min,children:[
    IconButton.filledTonal(onPressed:action,tooltip:label,icon:Icon(icon),style:IconButton.styleFrom(backgroundColor:const Color(0xb5222226),foregroundColor:Colors.white)),
    Text(label,style:const TextStyle(fontSize:10,shadows:[Shadow(color:Colors.black,blurRadius:6)])),
  ]));
  @override Widget build(BuildContext context)=>siteTarget!=null?siteScreen():Directionality(textDirection:ar?TextDirection.rtl:TextDirection.ltr,child:PopScope(canPop:!full,onPopInvokedWithResult:(didPop,_) {if(!didPop&&full)unawaited(toggleFull());},child:Scaffold(
    appBar:full?null:AppBar(title:Row(children:[Image.asset('assets/brand/logo-full.png',height:38,width:38,fit:BoxFit.contain),const SizedBox(width:8),Expanded(child:Text(title,maxLines:1,overflow:TextOverflow.ellipsis))]),actions:[
      IconButton(tooltip:t('بحث إيجي شو','Search EGYSHOW'),icon:const Icon(Icons.search_rounded),onPressed:searchLibrary),
      IconButton(tooltip:t('اللغة','Language'),icon:const Icon(Icons.translate),onPressed:chooseLanguage),
      if(ads.privacyRequired)IconButton(tooltip:t('خصوصية الإعلانات','Ad privacy'),icon:const Icon(Icons.privacy_tip_outlined),onPressed:ads.privacyOptions),
    ]),
    body:full?(reelActive?reelsSurface():surface()):SafeArea(child:ListView(children:[
      if(target==null&&externalMedia==null&&!busy&&error.isEmpty)startPanel() else AspectRatio(aspectRatio:video?.value.isInitialized==true ? video!.value.aspectRatio.clamp(0.5,2.4).toDouble() : 16/9,child:surface()),
      Padding(padding:const EdgeInsets.all(16),child:Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
        if(target==null&&externalMedia==null)Padding(padding:const EdgeInsets.only(bottom:12),child:OutlinedButton.icon(
          style:OutlinedButton.styleFrom(minimumSize:const Size(0,52)),onPressed:searchLibrary,icon:const Icon(Icons.search),label:Text(t('بحث في إيجي شو','Search EGYSHOW')))),
        Row(children:[
          if(target!=null||externalMedia!=null)...[IconButton.filledTonal(onPressed:pickLocal,tooltip:t('فيديوهات الهاتف','Phone videos'),icon:const Icon(Icons.folder_open)),const SizedBox(width:10)],
          Expanded(child:FilledButton.tonalIcon(style:FilledButton.styleFrom(minimumSize:const Size(0,50)),onPressed:enterLink,icon:const Icon(Icons.link),label:Text(t('رابط يوتيوب أو موقع فيديو','YouTube or video URL')))),
        ]),
        if(externalMedia!=null&&links.isNotEmpty)...[
          const SizedBox(height:20),
          Row(children:[const Icon(Icons.dns_outlined,size:18),const SizedBox(width:8),Text(t('مصادر الفيديو','Video sources')),const Spacer(),
            IconButton(tooltip:t('تحديث المصادر','Refresh sources'),onPressed:busy?null:retryCurrent,icon:const Icon(Icons.refresh))]),
          Wrap(spacing:8,runSpacing:4,children:List.generate(links.length,(i){
            final f=links[i].format;
            return ChoiceChip(label:Text('${serverName(i)}${f==null?"":" · ${formatName(f)}"}'),selected:linkIndex==i,
              onSelected:busy||linkIndex==i?null:(_)=>playExternal(externalMedia!,preferred:i));
          })),
        ],
      ])),
      if(externalMedia!=null)Padding(padding:const EdgeInsets.symmetric(horizontal:16),child:Row(children:[
        const Icon(Icons.speed),const SizedBox(width:8),Text(t('سرعة التشغيل','Playback speed')),const Spacer(),
        DropdownButton<double>(value:speed,items:[0.5,0.75,1.0,1.25,1.5,2.0].map((v)=>DropdownMenuItem(value:v,child:Text('${v}x'))).toList(),onChanged:(v){if(v!=null){setState(()=>speed=v);video?.setPlaybackSpeed(v);}})
      ])),
      if(target!=null)Padding(padding:const EdgeInsets.all(16),child:Column(crossAxisAlignment:CrossAxisAlignment.start,children:[
        Text(title,style:const TextStyle(fontSize:22,fontWeight:FontWeight.bold)),
        const SizedBox(height:12),
        Row(children:[Text(t('سرعة التشغيل','Playback speed')),const Spacer(),DropdownButton<double>(value:speed,items:[0.5,0.75,1.0,1.25,1.5,2.0].map((v)=>DropdownMenuItem(value:v,child:Text('${v}x'))).toList(),onChanged:(v){if(v!=null){setState(()=>speed=v);video?.setPlaybackSpeed(v);}})]),
        if(target?.type=='episode')...[
          if(episodesLoading)const LinearProgressIndicator(minHeight:2),
          if(episodes.isEmpty&&!episodesLoading&&episodeMediaId!=null)TextButton.icon(onPressed:()=>loadEpisodes(target!,episodeMediaId!),icon:const Icon(Icons.refresh),label:Text(t('إعادة تحميل الحلقات','Reload episodes'))),
          if(episodes.isNotEmpty)episodeStrip(),
        ],
        if(episodeIndex>=0) ...[Row(children:[IconButton(onPressed:episodeIndex>0&&!busy?()=>goEpisode(-1):null,icon:const Icon(Icons.skip_previous)),Expanded(child:Text(currentEpisodeLabel,textAlign:TextAlign.center)),IconButton(onPressed:episodeIndex+1<episodes.length&&!busy?()=>goEpisode(1):null,icon:const Icon(Icons.skip_next))]),SwitchListTile(contentPadding:EdgeInsets.zero,title:Text(t('التشغيل التلقائي','Autoplay next episode')),value:autoNext,onChanged:changeAutoNext),OutlinedButton.icon(onPressed:busy?null:chooseEpisode,icon:const Icon(Icons.playlist_play),label:Text(t('كل الحلقات','All episodes'))),if(reelsMode)FilledButton.icon(onPressed:busy?null:toggleFull,icon:const Icon(Icons.swipe_vertical),label:Text(t('مشاهدة ريلز','Watch reels'))),],
        const SizedBox(height:12),Text(t('سيرفرات المشاهدة','Playback servers'),style:const TextStyle(fontSize:18,fontWeight:FontWeight.bold)),
        const SizedBox(height:10),
        SwitchListTile(contentPadding:EdgeInsets.zero,title:Text(t('التبديل التلقائي عند فشل السيرفر','Automatic server fallback')),value:automaticServers,onChanged:busy?null:changeAutomaticServers),
        Wrap(spacing:8,runSpacing:8,children:List.generate(sources.length,(i)=>ChoiceChip(avatar:failedServers.contains(i)?const Icon(Icons.error_outline,size:18,color:Colors.orangeAccent):null,label:Text(serverFormats.containsKey(i)?'${serverName(i)} · ${serverFormats[i]}':serverName(i)),selected:index==i&&!failedServers.contains(i),onSelected:busy?null:(_)=>switchServer(i)))),
        if(sources.isNotEmpty)OutlinedButton.icon(onPressed:busy?null:chooseServer,icon:const Icon(Icons.dns_outlined),label:Text(t('اختيار السيرفر','Choose server'))),
        if(error.isNotEmpty)Padding(padding:const EdgeInsets.only(top:16),child:Text(error,style:const TextStyle(color:Colors.orangeAccent))),
      ])),
      if((target!=null || externalMedia!=null) && video?.value.isInitialized==true) PlayerNativeAd(ads:ads,ar:ar),
    ])),
  )));
}
