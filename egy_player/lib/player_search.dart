import 'package:flutter/material.dart';

typedef RowData = Map<String,dynamic>;
typedef Lookup = Future<RowData> Function(String);

String searchPath(String term,int page)=>Uri(path:'/api/v1/mobile/guest/search',queryParameters:{
  'q':term.trim(),'page':'$page','limit':'40',
}).toString();

String targetLink(int id,bool ar,{int? parent,bool short=false})=>Uri(
  scheme:'egyplayer',host:'play',queryParameters:{
    'type':parent==null?'movie':'episode','id':'$id','lang':ar?'ar':'en',
    if(parent!=null)'media_id':'$parent',if(short)'mode':'reels',
  }).toString();

class PlayerSearch extends StatefulWidget {
  const PlayerSearch({super.key,required this.ar,required this.lookup,required this.link});
  final bool ar;
  final Lookup lookup;
  final Uri? Function(String) link;
  @override State<PlayerSearch> createState()=>_SearchState();
}

class _SearchState extends State<PlayerSearch> {
  final field=TextEditingController();
  String tr(String a,String b)=>widget.ar?a:b;
  int epoch=0,page=1,pages=1;
  bool loading=false;
  String query='',message='';
  List<RowData> results=[];
  RowData? series;
  List<RowData> episodes=[];
  int numOf(dynamic v)=>int.tryParse('$v')??0;
  List<RowData> rows(dynamic data)=>data is List?data.whereType<RowData>().where((e)=>numOf(e['id'])>0).toList():[];
  String title(RowData row){
    final a=(row['title_ar']??'').toString(),b=(row['title_en']??'').toString();
    return widget.ar&&a.isNotEmpty?a:b.isNotEmpty?b:a;
  }
  @override void dispose(){field.dispose();super.dispose();}
  void reset(){
    epoch++;
    setState((){series=null;episodes=[];results=[];loading=false;query='';message='';pages=page=1;});
  }
  Future<void> find([int next=1])async{
    final term=field.text.trim();
    if(term.isEmpty){reset();return;}
    FocusScope.of(context).unfocus();
    final url=widget.link(term);
    if(url!=null){Navigator.pop(context,url.toString());return;}
    if(term.contains('://')||term.startsWith('www.')){
      reset();setState(()=>message=tr('استخدم رابط HTTPS صالحًا','Use a valid HTTPS link'));return;
    }
    final stamp=++epoch;
    setState((){loading=true;message='';series=null;query=term;results=[];page=next;pages=1;});
    try{
      final data=await widget.lookup(searchPath(term,next));
      if(!mounted||stamp!=epoch)return;
      setState((){
        results=rows(data['items']).where((r)=>['movie','series','short_series'].contains(r['media_type'])).toList();
        pages=numOf(data['totalPages']);
        if(results.isEmpty)message=tr('لا توجد نتائج لهذا الاسم','No matches found');
      });
    }catch(_){if(mounted&&stamp==epoch)setState(()=>message=tr('تعذّر البحث. حاول مرة أخرى.','Search failed. Try again.'));}
    finally{if(mounted&&stamp==epoch)setState(()=>loading=false);}
  }
  Future<void> select(RowData r)async{
    final id=numOf(r['id']);
    if(series!=null||r['media_type']=='movie'){
      Navigator.pop(context,targetLink(id,widget.ar,parent:series==null?null:numOf(series!['id']),short:series?['media_type']=='short_series'));return;
    }
    final stamp=++epoch;
    setState((){loading=true;message='';});
    try{
      final data=await widget.lookup('/api/v1/mobile/guest/media/$id');
      if(!mounted||epoch!=stamp)return;
      final items=rows(data['media']?['episodes'])..sort((a,b){
        final season=numOf(a['season_number']).compareTo(numOf(b['season_number']));
        return season!=0?season:numOf(a['episode_number']).compareTo(numOf(b['episode_number']));
      });
      setState((){series=r;episodes=items;if(items.isEmpty)message=tr('لا توجد حلقات متاحة','No episodes available');});
    }catch(_){if(mounted&&epoch==stamp)setState(()=>message=tr('تعذّر تحميل الحلقات','Could not load episodes'));}
    finally{if(mounted&&epoch==stamp)setState(()=>loading=false);}
  }
  void back(){setState((){series=null;message='';});}
  @override Widget build(BuildContext context){
    final items=series==null?results:episodes;
    return PopScope(canPop:series==null,onPopInvokedWithResult:(didPop,_){if(!didPop)back();},child:Scaffold(
      appBar:AppBar(title:Text(series==null?tr('بحث إيجي شو','EGYSHOW search'):title(series!),maxLines:1,overflow:TextOverflow.ellipsis),
        leading:BackButton(onPressed:()=>series==null?Navigator.pop(context):back())),
      body:SafeArea(child:Column(children:[
        if(series==null)Padding(padding:const EdgeInsets.all(16),child:TextField(
          autofocus:true,controller:field,textInputAction:TextInputAction.search,onSubmitted:(_)=>find(),
          onChanged:(_)=>reset(),decoration:InputDecoration(
            hintText:tr('اسم فيلم أو مسلسل أو رابط فيديو','Title or video URL'),
            filled:true,border:OutlineInputBorder(borderRadius:BorderRadius.circular(18),borderSide:BorderSide.none),
            prefixIcon:IconButton(onPressed:()=>find(),icon:const Icon(Icons.search)),
            suffixIcon:field.text.isEmpty?null:IconButton(onPressed:(){field.clear();reset();},icon:const Icon(Icons.close)),
          ))),
        if(loading)const LinearProgressIndicator(),
        if(message.isNotEmpty)Padding(padding:const EdgeInsets.all(12),child:Text(message)),
        if(query.isEmpty&&message.isEmpty)Padding(padding:const EdgeInsets.all(24),child:Text(tr('اكتب الاسم واضغط بحث لعرض النتائج','Enter a title and press search'),style:const TextStyle(color:Colors.white60))),
        Expanded(child:ListView.builder(key:ValueKey('$query:$page:${series?["id"]}'),itemCount:items.length,itemBuilder:(context,i){
          final row=items[i],poster=(items[i]['poster_path']??'').toString();
          final ep=series!=null;
          final type=switch(row['media_type']){'movie'=>tr('فيلم','Movie'),'series'=>tr('مسلسل','Series'),_=>tr('مسلسل قصير','Short series')};
          final season=row['season_number']??1,number=row['episode_number']??i+1;
          return ListTile(contentPadding:const EdgeInsets.symmetric(horizontal:18,vertical:6),
            leading:ep?const Icon(Icons.play_circle_outline):SizedBox(width:42,height:56,child:ClipRRect(borderRadius:BorderRadius.circular(7),child:poster.startsWith('https://')?Image.network(poster,fit:BoxFit.cover,cacheWidth:126,errorBuilder:(_,a,b)=>const Icon(Icons.movie_outlined)):const Icon(Icons.movie_outlined))),
            title:Text(ep?tr('الموسم $season · الحلقة $number','Season $season · Episode $number'):title(row),maxLines:2,overflow:TextOverflow.ellipsis),
            subtitle:Text(ep?title(row):[type,row['release_year']].whereType<Object>().join('  ·  '),maxLines:1,overflow:TextOverflow.ellipsis),
            trailing:Icon(ep||row['media_type']=='movie'?Icons.play_arrow_rounded:Icons.chevron_right,color:Colors.redAccent),
            onTap:loading?null:()=>select(row));
        })),
        if(series==null&&!loading&&(pages>1||page>1))Row(mainAxisAlignment:MainAxisAlignment.spaceEvenly,children:[
          TextButton(onPressed:page>1?()=>find(page-1):null,child:Text(tr('السابق','Previous'))),
          Text('$page / ${pages<page?page:pages}'),
          TextButton(onPressed:page<pages?()=>find(page+1):null,child:Text(tr('التالي','Next'))),
        ]),
      ]))));
  }
}
