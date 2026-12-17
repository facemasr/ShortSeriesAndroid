import 'package:flutter_test/flutter_test.dart';
import 'package:player/local_media_resolver.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

void main(){
  test('YouTube share, watch, shorts and live URLs',(){
    for(final path in ['youtu.be/abcdefghijk?t=5','www.youtube.com/watch?v=abcdefghijk','youtube.com/shorts/abcdefghijk','m.youtube.com/live/abcdefghijk']){
      expect(youtubeId(Uri.parse('https://$path')),'abcdefghijk');
    }
    expect(youtubeId(Uri.parse('https://youtube.com.fake.org/watch?v=abcdefghijk')),isNull);
  });
  test('redirect, relative URLs, signed query, metadata and duplicates',() async {
    final client=MockClient((req) async=>req.url.path=='/start'
      ?http.Response('',302,headers:{'location':'/show/index'})
      :http.Response('''<video><source src="a.m3u8?t=1&amp;k=4"><source src="a.m3u8?t=1&amp;k=4"></video>
      <meta property="og:video" content="https://cdn.example.com/clip.mp4">
      <iframe src="javascript:alert(1)"></iframe><video src="https://127.0.0.1/private.mp4"></video>''',200,headers:{'content-type':'text/html'}));
    final result=await resolveVideo(client,Uri.parse('https://example.org/start'));
    expect(result.map((e)=>e.uri.toString()),['https://example.org/show/a.m3u8?t=1&k=4','https://cdn.example.com/clip.mp4']);
  });
  test('structured video metadata',(){
    expect(declaredVideoSources(Uri.parse('https://example.org/page'),'<script type="application/ld+json">{"@type":"VideoObject","contentUrl":"/video.mpd"}</script>',external:true).single.uri.path,'/video.mpd');
  });
}
