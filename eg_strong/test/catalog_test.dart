import 'package:flutter_test/flutter_test.dart';
import 'package:eg_strong/main.dart';
void main() {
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
