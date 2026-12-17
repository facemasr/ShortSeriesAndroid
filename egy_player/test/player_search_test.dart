import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:player/local_media_resolver.dart';
import 'package:player/player_search.dart';
import 'package:player/main.dart' show PlayTarget;

void main(){
  test('pages and episode targets preserve the parent and language',(){
    final uri=Uri.parse(searchPath(' عمر & علي ',2));
    expect(uri.queryParameters['q'],'عمر & علي');
    expect(uri.queryParameters['page'],'2');
    final ep=PlayTarget.parse(targetLink(52,true,parent:43,short:true))!;
    expect(ep.mediaId,43);
    expect(ep.reels,isTrue);
    expect(PlayTarget.parse(targetLink(28,false))!.type,'movie');
  });
  testWidgets('no catalogue before submit or after clearing a pending search',(tester)async{
    var calls=0;
    await tester.pumpWidget(MaterialApp(home:PlayerSearch(ar:false,link:(_)=>null,lookup:(path)async{
      calls++;
      await Future<void>.delayed(const Duration(milliseconds:50));
      return {'items':[<String,dynamic>{'id':1,'media_type':'movie','title_en':'Demo'}]};
    })));
    await tester.enterText(find.byType(TextField),'Demo');
    expect(calls,0);
    await tester.testTextInput.receiveAction(TextInputAction.search);
    await tester.pump();
    expect(calls,1);
    await tester.tap(find.byIcon(Icons.close));
    await tester.pumpAndSettle();
    expect(find.text('Demo'),findsNothing);
    expect(calls,1);
  });
  test('combines multiple players, skips failures and duplicates',()async{
    final client=MockClient((req)async{
      if(req.url.path=='/embed/3')return http.Response('',403);
      return http.Response(req.url.path=='/'?
        '<iframe src="/embed/1"></iframe><button data-server-url="/embed/2"></button><iframe src="/embed/3"></iframe><a href="/demo.mp4">demo</a>':
        '<video src="${req.url.path}.m3u8"></video><video src="/demo.mp4"></video>',200,headers:{'content-type':'text/html'});
    });
    final items=await resolveVideo(client,Uri.parse('https://example.org/'));
    expect(items.map((s)=>s.uri.path),['/demo.mp4','/embed/1.m3u8','/embed/2.m3u8']);
  });
}
