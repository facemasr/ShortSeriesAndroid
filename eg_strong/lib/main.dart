import 'dart:async';
import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:http/http.dart' as http;

const configuredBase = String.fromEnvironment('EG_STRONG_API_BASE');
const base = configuredBase == '' ? 'https://deft.yacinelive.com/api/' : configuredBase;
const player = MethodChannel('com.egyshow.egstrong/player');
typedef Json = Map<String,dynamic>;

Uri? streamUrl(Object? value) {
  if (value is! String) return null;
  final uri=Uri.tryParse(value.trim());
  if(uri==null || uri.scheme!='https' || uri.host.isEmpty || uri.userInfo.isNotEmpty || uri.hasFragment) return null;
  return uri;
}

class CatalogApi {
  final http.Client client;
  final Uri root;
  CatalogApi(this.client, String address): root=Uri.parse(address.endsWith('/')?address:'$address/') {
    if(root.scheme!='https'||root.host.isEmpty||root.userInfo.isNotEmpty||root.hasQuery||root.hasFragment) {
      throw const FormatException('Configure an authorized HTTPS API base.');
    }
  }
  Future<dynamic> get(String path) async {
    final url=root.resolve(path);
    if(url.origin!=root.origin||!url.path.startsWith(root.path)) throw const FormatException('Invalid path');
    final request=http.Request('GET',url)..followRedirects=false..headers['Accept']='application/json';
    final response=await client.send(request).timeout(const Duration(seconds:15));
    if(response.statusCode!=200) {await response.stream.drain<void>().timeout(const Duration(seconds:5)); throw StateError('HTTP ${response.statusCode}');}
    final bytes=<int>[];
    await for(final chunk in response.stream.timeout(const Duration(seconds:15))) {
      bytes.addAll(chunk);
      if(bytes.length>8*1024*1024) throw const FormatException('Response too large');
    }
    return jsonDecode(utf8.decode(bytes));
  }
  static List<Json> rows(dynamic payload, String key) {
    dynamic v=payload;
    for(int i=0;i<4 && v is Map;i++){
      final m=v;
      v=m[key]??m['data']??m['results']??m['items'];
    }
    if(v is! List) throw const FormatException('Unsupported catalog response');
    return v.whereType<Map>().map((m)=>Map<String,dynamic>.from(m)).toList();
  }
  Future<List<Json>> categories() async=>rows(await get('categories'),'categories');
  Future<List<Json>> children(String id) async=>rows(await get('categories/${Uri.encodeComponent(id)}'),'categories');
  Future<List<Json>> events() async=>rows(await get('events'),'events');
  Future<List<Json>> channels(String id) async=>rows(await get('categories/${Uri.encodeComponent(id)}/channels'),'channels');
  Future<dynamic> details(String type,String id) =>get('$type/${Uri.encodeComponent(id)}');
}

String titleOf(Json row) {
  final a=row['team_1'],b=row['team_2'];
  if(a is Map && b is Map) return '${a['name']??'—'} vs ${b['name']??'—'}';
  return (row['name']??row['title']??row['channel_name']??row['event_name']??'—').toString();
}
String idOf(Json row)=>(row['id']??row['category_id']??row['channel_id']??row['event_id']??'').toString();

List<Uri> sources(dynamic payload) {
  final result=<Uri>{};
  void visit(dynamic node,int depth) {
    if(depth>5)return;
    if(node is List){for(final entry in node) {visit(entry,depth+1);}return;}
    if(node is String){final url=streamUrl(node);if(url!=null)result.add(url);return;}
    if(node is Map) {
      // Direct media only. Protected streams require an authorized playback integration.
      if(node['drm']!=null || (node['headers'] is Map && (node['headers'] as Map).isNotEmpty) || (node['user_agent'] is String && (node['user_agent'] as String).isNotEmpty)) return;
      for(final key in ['stream_url','playback_url','video_url','hls_url','dash_url','url','sources','streams','links','data','channel','event']){
        if(node.containsKey(key))visit(node[key],depth+1);
      }
    }
  }
  visit(payload,0);
  return result.toList();
}

void main()=>runApp(const StrongApp());
class StrongApp extends StatelessWidget {
  const StrongApp({super.key});
  @override Widget build(BuildContext context)=>MaterialApp(
    title:'EG Strong',debugShowCheckedModeBanner:false,
    theme:ThemeData.dark(useMaterial3:true).copyWith(colorScheme:ColorScheme.fromSeed(seedColor:const Color(0xffe62634),brightness:Brightness.dark)),
    localizationsDelegates:GlobalMaterialLocalizations.delegates,
    supportedLocales:const [Locale('ar'),Locale('en')],
    home:const CatalogPage(),
  );
}
class CatalogPage extends StatefulWidget {
  const CatalogPage({super.key});
  @override State<CatalogPage> createState()=>_CatalogPageState();
}
class _CatalogPageState extends State<CatalogPage>{
  final client=http.Client();
  CatalogApi? api;
  List<Json> entries=[];
  bool busy=false;
  String? error;
  String mode='categories',query='',heading='';
  String? activeId;
  final history=<({String mode,String? id,String label})>[];
  int generation=0;
  final search=TextEditingController();
  bool get ar=>Localizations.localeOf(context).languageCode=='ar';
  String tr(String a,String e)=>ar?a:e;
  @override void initState(){super.initState();try{api=CatalogApi(client,base);}catch(_){error='CONFIG';} if(api!=null)unawaited(load('categories'));}
  @override void dispose(){client.close();search.dispose();super.dispose();}
  Future<void> load(String next,{String? id,String label=''}) async {
    if(api==null)return;
    final current=++generation;
    setState((){busy=true;error=null;entries=[];mode=next;activeId=id;heading=label;query='';search.clear();});
    try{
      final data=next=='events'?await api!.events():next=='channels'?await api!.channels(id!):next=='children'?await api!.children(id!):await api!.categories();
      if(mounted&&current==generation)setState(()=>entries=data);
    }catch(e){if(mounted&&current==generation)setState(()=>error=e.toString());}
    finally{if(mounted&&current==generation)setState(()=>busy=false);}
  }
  Future<void> open(Json row) async {
    final id=idOf(row); if(id.isEmpty)return;
    if(mode=='categories'||mode=='children'){
      history.add((mode:mode,id:activeId,label:heading));
      final count=int.tryParse('${row['child_count']??0}')??0;
      await load(count>0?'children':'channels',id:id,label:titleOf(row));return;
    }
    if(busy)return;
    final current=++generation;
    setState(()=>busy=true);
    try{
      final data=await api!.details(mode=='events'?'event':'channel',id);
      if(!mounted||current!=generation)return;
      final links=sources(data);
      if(links.isEmpty)throw StateError('No direct media URL supplied by provider');
      final selected=await showModalBottomSheet<Uri>(context:context,builder:(ctx)=>SafeArea(child:ListView(shrinkWrap:true,children:[
        Padding(padding:const EdgeInsets.all(16),child:Text(titleOf(row),style:Theme.of(ctx).textTheme.titleLarge)),
        for(int i=0;i<links.length;i++)ListTile(leading:const Icon(Icons.play_circle_outline),title:Text('${tr('المصدر','Source')} ${i+1}'),onTap:()=>Navigator.pop(ctx,links[i])),
      ])));
      if(selected!=null&&mounted&&current==generation)await player.invokeMethod('play',selected.toString());
    }catch(e){if(mounted&&current==generation)ScaffoldMessenger.of(context).showSnackBar(SnackBar(content:Text(e.toString())));}
    finally{if(mounted&&current==generation)setState(()=>busy=false);}
  }
  Future<void> goBack() async {
    if(history.isEmpty){await load('categories');return;}
    final previous=history.removeLast();
    await load(previous.mode,id:previous.id,label:previous.label);
  }
  @override Widget build(BuildContext context){
    final visible=entries.where((row)=>titleOf(row).toLowerCase().contains(query.toLowerCase())).toList();
    return Scaffold(
      appBar:AppBar(title:const Text('EG Strong',style:TextStyle(fontWeight:FontWeight.w900)),leading:history.isNotEmpty?IconButton(onPressed:busy?null:goBack,icon:const Icon(Icons.arrow_back)):null,actions:[IconButton(tooltip:tr('تحديث','Refresh'),onPressed:busy?null:()=>load(mode,id:activeId,label:heading),icon:const Icon(Icons.refresh))]),
      body:Column(children:[
        Padding(padding:const EdgeInsets.all(12),child:TextField(controller:search,onChanged:(v)=>setState(()=>query=v),decoration:InputDecoration(prefixIcon:const Icon(Icons.search),hintText:tr('ابحث في القائمة','Search this list'),border:const OutlineInputBorder()))),
        if(heading.isNotEmpty)Padding(padding:const EdgeInsets.all(8),child:Text(heading,style:Theme.of(context).textTheme.titleLarge)),
        if(busy)const LinearProgressIndicator(),
        Expanded(child:error!=null?Center(child:Padding(padding:const EdgeInsets.all(24),child:Column(mainAxisSize:MainAxisSize.min,children:[Text(error=='CONFIG'?tr('عنوان API غير صالح','Invalid API endpoint'):tr('تعذر الاتصال أو قراءة بيانات الخادم','Could not connect or read API data'),textAlign:TextAlign.center),const SizedBox(height:8),Text(error!,textAlign:TextAlign.center),const SizedBox(height:16),FilledButton.icon(onPressed:busy?null:()=>load(mode,id:activeId,label:heading),icon:const Icon(Icons.refresh),label:Text(tr('إعادة المحاولة','Retry')))]))):visible.isEmpty&&!busy?Center(child:Text(tr('لا توجد نتائج','No results'))):ListView.builder(itemCount:visible.length,itemBuilder:(ctx,i)=>Card(child:ListTile(
          leading:Icon((mode=='categories'||mode=='children')?Icons.folder_outlined:mode=='events'?Icons.sports_soccer:Icons.live_tv),
          title:Text(titleOf(visible[i])),trailing:const Icon(Icons.chevron_right),
          onTap:busy?null:()=>open(visible[i]),
        )))),
      ]),
      bottomNavigationBar:NavigationBar(selectedIndex:mode=='events'?1:0,onDestinationSelected:(i){history.clear();load(i==0?'categories':'events');},destinations:[
        NavigationDestination(icon:const Icon(Icons.live_tv),label:tr('القنوات','Channels')),
        NavigationDestination(icon:const Icon(Icons.sports_soccer),label:tr('المباريات','Events')),
      ]),
    );
  }
}
