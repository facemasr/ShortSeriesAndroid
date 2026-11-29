import 'package:flutter_test/flutter_test.dart';
import 'package:eg_strong/main.dart';
void main() {
  test('default API is configured even when build variable is blank', () {
    expect(Uri.parse(base).scheme, 'https');
    expect(Uri.parse(base).host, isNotEmpty);
  });
  test('original event team fields form the display title', () {
    expect(titleOf({'team_1':{'name':'A'},'team_2':{'name':'B'}}), 'A vs B');
  });
  test('original detail response accepts direct stream records', () {
    expect(sources({'data':[{'name':'HD','url':'https://example.org/live.m3u8','url_type':0}]}).length,1);
    expect(sources({'data':[{'url':'https://example.org/a.mpd','drm':{'type':'widevine'}}]}),isEmpty);
  });
  test('accepts only HTTPS without userinfo or fragment', () {
    expect(streamUrl('https://example.org/live.m3u8'), isNotNull);
    expect(streamUrl('http://example.org/live.m3u8'), isNull);
    expect(streamUrl('https://user:pass@example.org/a'), isNull);
  });
  test('normalizes common catalog envelopes', () {
    expect(CatalogApi.rows({'data':{'categories':[{'id':1,'name':'News'}]}},'categories').length,1);
    expect(()=>CatalogApi.rows({'error':'denied'},'categories'),throwsFormatException);
  });
  test('finds unique direct HTTPS URLs in explicit source fields', () {
    final links=sources({'data':{'sources':[{'stream_url':'https://example.org/a.m3u8'},{'stream_url':'https://example.org/a.m3u8'},{'stream_url':'http://example.org/b'}]}});
    expect(links.length,1);
  });
}
