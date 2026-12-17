import 'dart:convert';
import 'dart:io';
import 'package:html/parser.dart' as html;
import 'package:http/http.dart' as http;
import 'package:video_player/video_player.dart';
import 'package:youtube_explode_dart/youtube_explode_dart.dart' as yt;

class DeclaredVideoSource {
  const DeclaredVideoSource(this.uri, this.format);
  final Uri uri;
  final VideoFormat? format;
}

VideoFormat? declaredFormat(Uri uri, String mime) {
  final path = uri.path.toLowerCase();
  final type = mime.split(';').first.trim().toLowerCase();
  if (path.endsWith('.m3u8') || type.contains('mpegurl')) return VideoFormat.hls;
  if (path.endsWith('.mpd') || type == 'application/dash+xml') return VideoFormat.dash;
  if (type.startsWith('video/') ||
      const ['.mp4', '.webm', '.m4v', '.mkv', '.mov'].any((ext) => path.endsWith(ext))) {
    return VideoFormat.other;
  }
  return null;
}


bool publicLink(Uri u) {
  if(u.scheme!='https'||u.userInfo.isNotEmpty||u.port!=443) return false;
  final h=u.host.toLowerCase();
  return RegExp(r'^[a-z0-9.-]+\.[a-z]{2,}$').hasMatch(h) &&
      !h.endsWith('.local') && !h.endsWith('.localhost') && !h.endsWith('.internal') &&
      InternetAddress.tryParse(h)==null;
}

String? youtubeId(Uri u) {
  if(!publicLink(u)) return null;
  final host=u.host;
  final parts=u.pathSegments;
  String? id;
  if(host=='youtu.be'&&parts.isNotEmpty){
    id=parts.first;
  }else if(host=='youtube.com'||host.endsWith('.youtube.com')||host=='www.youtube-nocookie.com'){
    if(u.path=='/watch') id=u.queryParameters['v'];
    if(parts.length>=2&&['shorts','embed','live','v'].contains(parts.first)) id=parts[1];
  }
  return id!=null&&RegExp(r'^[a-zA-Z0-9_-]{11}$').hasMatch(id)?id:null;
}

Future<List<DeclaredVideoSource>> youtubeSources(String id) async {
  final api=yt.YoutubeExplode();
  try {
    final videoId=yt.VideoId(id);
    final streams=api.videos.streams;
    try {
      final manifest=await streams.getManifest(videoId).timeout(const Duration(seconds:16));
      final muxed=manifest.muxed.toList()..sort((a,b)=>b.bitrate.compareTo(a.bitrate));
      final choices=[for(final s in muxed) if(publicLink(s.url)) DeclaredVideoSource(s.url,VideoFormat.other)];
      if(choices.isNotEmpty)return choices;
    }catch(_){}
    final live=Uri.parse(await streams.getHttpLiveStreamUrl(videoId).timeout(const Duration(seconds:8)));
    if(publicLink(live))return [DeclaredVideoSource(live,VideoFormat.hls)];
    return [];
  }finally{api.close();}
}

List<DeclaredVideoSource> declaredVideoSources(Uri page,String markup,{bool external=false}) {
  if(!external&&page.host!='egyshow.com')return [];
  if(!publicLink(page))return [];
  final doc=html.parse(markup);
  final result=<DeclaredVideoSource>[];
  final seen=<Uri>{};
  final base=page.tryResolveSafe(doc.querySelector('base[href]')?.attributes['href'])??page;
  void add(String? raw,{String mime='',bool embedded=false}){
    final uri=base.tryResolveSafe(raw);
    if(uri==null||uri==page||seen.contains(uri))return;
    if(!external&&(embedded||uri.host!=page.host))return;
    final fmt=declaredFormat(uri,mime);
    if(embedded&&fmt==null&&youtubeId(uri)==null)return;
    seen.add(uri);
    result.add(DeclaredVideoSource(uri,fmt));
  }
  for(final el in doc.querySelectorAll('video,video source')){
    add(el.attributes['src']??el.attributes['data-src'],mime:el.attributes['type']??'');
  }
  void structured(dynamic value){
    if(value is List){for(final item in value){structured(item);}}
    if(value is Map){
      if(value['@type']=='VideoObject'){
        if(value['contentUrl'] is String)add(value['contentUrl']);
        if(value['embedUrl'] is String)add(value['embedUrl'],embedded:true);
      }
      structured(value['@graph']);
    }
  }
  for(final node in doc.querySelectorAll('script[type="application/ld+json"]')){
    try{structured(jsonDecode(node.text));}on FormatException{continue;}
  }
  for(final el in doc.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"],meta[itemprop="contentUrl"],iframe[src]')){
    add(el.attributes['content']??el.attributes['src'],embedded:el.localName=='iframe');
  }
  return result;
}

extension on Uri {
  Uri? tryResolveSafe(String? raw){
    if(raw==null||raw.trim().isEmpty)return null;
    try{
      final u=resolve(raw.trim()).removeFragment();
      return publicLink(u)?u:null;
    }on FormatException{return null;}
  }
}

Future<List<DeclaredVideoSource>> resolveVideo(http.Client client,Uri page,{bool nested=false}) async {
  for(var hop=0;hop<5;hop++){
    final id=youtubeId(page);
    if(id!=null)return youtubeSources(id);
    final fmt=declaredFormat(page,'');
    if(fmt!=null)return [DeclaredVideoSource(page,fmt)];
    if(!publicLink(page))return [DeclaredVideoSource(page,null)];
    final request=http.Request('GET',page)..followRedirects=false;
    final response=await client.send(request).timeout(const Duration(seconds:8));
    final mime=response.headers['content-type']?.toLowerCase()??'';
    if(response.statusCode!=200||!mime.contains('html')){
      await response.stream.listen((_){ }).cancel();
      if(const [301,302,303,307,308].contains(response.statusCode)){
        final next=page.tryResolveSafe(response.headers['location']);
        if(next==null)break;
        page=next;
        continue;
      }
      if(response.statusCode>=400)return [];
      return [DeclaredVideoSource(page,declaredFormat(page,mime))];
    }
    final bytes=<int>[];
    const limit=1024*1024;
    await for(final chunk in response.stream.timeout(const Duration(seconds:6))){
      bytes.addAll(chunk.take(limit-bytes.length));
      if(bytes.length>=limit)break;
    }
    final markup=utf8.decode(bytes,allowMalformed:true);
    final found=declaredVideoSources(page,markup,external:true);
    final direct=found.where((s)=>youtubeId(s.uri)==null).toList();
    if(!nested){
      final doc=html.parse(markup);
      final frames=<Uri>{for(final s in found)if(youtubeId(s.uri)!=null)s.uri};
      for(final node in doc.querySelectorAll('iframe[src],iframe[data-src],[data-video],[data-embed],[data-server-url],a[href]')){
        final a=node.attributes;
        final u=page.tryResolveSafe(a['data-video']??a['data-embed']??a['data-server-url']??a['data-src']??a['src']??a['href']);
        if(u==null||u==page)continue;
        final fmt=declaredFormat(u,'');
        if(fmt!=null){direct.add(DeclaredVideoSource(u,fmt));continue;}
        if(node.localName=='a'&&a['data-video']==null&&a['data-embed']==null&&a['data-server-url']==null)continue;
        if(node.localName=='iframe'&&!RegExp(r'player|embed|video|stream|watch|/e/',caseSensitive:false).hasMatch(u.host+u.path))continue;
        frames.add(u);
      }
      final extra=await Future.wait(frames.take(5).map((u)async{
        try{
          return await resolveVideo(client,u,nested:true).timeout(Duration(seconds:youtubeId(u)==null?7:25));
        }catch(_){return <DeclaredVideoSource>[];}
      }));
      direct.addAll(extra.expand((e)=>e));
    }else{
      final ids=found.map((s)=>youtubeId(s.uri)).whereType<String>();
      if(ids.isNotEmpty&&direct.isEmpty)return youtubeSources(ids.first);
    }
    final seen=<Uri>{};
    return direct.where((s)=>seen.add(s.uri)).take(24).toList();
  }
  return [];
}
