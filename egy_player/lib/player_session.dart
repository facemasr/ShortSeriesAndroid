import 'package:audio_service/audio_service.dart';
import 'package:video_player/video_player.dart';

PlayerSession? session;

Future<void> initSession() async {
  session=await AudioService.init<PlayerSession>(
    builder:PlayerSession.new,
    config:const AudioServiceConfig(
      androidNotificationChannelId:'com.egyshow.player.playback',
      androidNotificationChannelName:'EGYPLAYER',
      androidNotificationIcon:'mipmap/ic_launcher',
      androidNotificationOngoing:true,
    ),
  );
}

class PlayerSession extends BaseAudioHandler {
  VideoPlayerController? _video;
  int _serial=0;
  void attach(VideoPlayerController video,String title){
    detach();
    _video=video;
    mediaItem.add(MediaItem(id:(++_serial).toString(),title:title,artist:'EGYPLAYER',duration:video.value.duration));
    video.addListener(_publish);
    _publish();
  }
  void detach(){
    if(_video==null)return;
    _video?.removeListener(_publish);
    _video=null;
    playbackState.add(PlaybackState());
    mediaItem.add(null);
  }
  bool _stopped=false;
  void _publish(){
    final v=_video?.value;
    if(v==null)return;
    final active=v.isPlaying&&!v.hasError;
    if(active)_stopped=false;
    final state=v.hasError||_stopped||v.isCompleted?AudioProcessingState.idle:v.isBuffering?AudioProcessingState.buffering:AudioProcessingState.ready;
    final old=playbackState.value;
    if(old.playing==active&&old.processingState==state&&old.speed==v.playbackSpeed&&
        (old.position-v.position).abs()<const Duration(seconds:1))return;
    playbackState.add(PlaybackState(
      controls:[active?MediaControl.pause:MediaControl.play,MediaControl.stop],
      systemActions:{MediaAction.seek},
      processingState:state,playing:active,updatePosition:v.position,speed:v.playbackSpeed,
    ));
  }
  @override Future<void> play() async {await _video?.play();}
  @override Future<void> pause() async {await _video?.pause();}
  @override Future<void> seek(Duration position) async {await _video?.seekTo(position);}
  @override Future<void> stop() async {
    _stopped=true;
    await pause();
    await super.stop();
  }
}
