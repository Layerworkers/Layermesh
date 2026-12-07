package de.farmmanager.app;
import android.app.*;
import android.content.Context;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import io.agora.rtc2.*;
import io.agora.rtc2.internal.EncryptionConfig;
import io.agora.rtc2.video.VideoCanvas;
import org.json.JSONObject;
import java.io.IOException;

// Receive-only camera. No local camera or microphone tracks are published.
final class CloudCameraViewer {
 private final Activity host;
 private final Dialog dialog;
 private final TextView status;
 private final FrameLayout frame;
 private final Handler timer=new Handler(Looper.getMainLooper());
 private RtcEngine engine;
 private boolean closed,received;
 private int publisher;
 private final Runnable timeout=this::onTimeout;
 private void onTimeout(){if(!closed&&!received)status.setText("Noch kein Kamerabild. Andere Kameraansicht schließen und erneut öffnen.");}
 CloudCameraViewer(Activity a,String name,Runnable onClosed){
  host=a;dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
  LinearLayout root=new LinearLayout(a);root.setOrientation(1);root.setBackgroundColor(0xff11191d);
  LinearLayout bar=new LinearLayout(a);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(16,12,16,12);
  Button back=new Button(a);back.setText("Schließen");back.setOnClickListener(v->dialog.dismiss());
  TextView title=new TextView(a);title.setText(name+" · Kamera");title.setTextColor(Color.WHITE);title.setTextSize(18);
  bar.addView(back);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));root.addView(bar);
  frame=new FrameLayout(a);frame.setBackgroundColor(Color.BLACK);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
  status=new TextView(a);status.setPadding(24,18,24,18);status.setTextColor(Color.WHITE);status.setText("Kamerasitzung wird angefordert …");root.addView(status);
  dialog.setContentView(root);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SECURE);
  dialog.setOnDismissListener(d->{close();onClosed.run();});dialog.show();dialog.getWindow().setLayout(-1,-1);
 }
 boolean active(){return !closed;}
 void error(String msg){if(!closed){status.setText(msg);timer.removeCallbacks(timeout);}}
 void start(JSONObject s){
  if(closed)return;
  try{
   String app=s.getString("appid"),channel=s.getString("channel"),token=s.getString("rtc_token");
   long local=s.getLong("client_uid");if(local<=0||local>0xffffffffL||app.isEmpty()||channel.isEmpty()||token.isEmpty())throw new IOException("Ungültige Kamera-Sitzung");
   publisher=(int)s.optLong("publisher_uid",0);
   RtcEngineConfig cfg=new RtcEngineConfig();cfg.mContext=host.getApplicationContext();cfg.mAppId=app;
   cfg.mEventHandler=new IRtcEngineEventHandler(){
    @Override public void onJoinChannelSuccess(String channel,int uid,int elapsed){host.runOnUiThread(()->{if(!closed&&!received)status.setText("Verbunden · warte auf Videobild …");});}
    @Override public void onUserJoined(int uid,int elapsed){host.runOnUiThread(()->{if(!closed&&(publisher==0||publisher==uid)){publisher=uid;attach(uid);}});}
    @Override public void onFirstRemoteVideoFrame(int uid,int width,int height,int elapsed){host.runOnUiThread(()->{if(!closed&&(publisher==0||publisher==uid)){received=true;timer.removeCallbacks(timeout);status.setText("LIVE · "+width+" × "+height);}});}
    @Override public void onUserOffline(int uid,int reason){host.runOnUiThread(()->{if(!closed&&publisher==uid){received=false;status.setText("Kamera hat den Stream beendet.");}});}
    @Override public void onError(int code){host.runOnUiThread(()->error("Videoverbindung fehlgeschlagen (RTC "+code+")."));}
    @Override public void onTokenPrivilegeWillExpire(String ignored){host.runOnUiThread(()->error("Kamerasitzung läuft ab. Bitte schließen und neu öffnen."));}
   };
   engine=RtcEngine.create(cfg);if(engine==null)throw new IOException("Video-SDK konnte nicht starten");
   engine.enableVideo();engine.enableLocalVideo(false);engine.enableLocalAudio(false);
   String mode=s.optString("encryption_mode","").toUpperCase(java.util.Locale.ROOT);
   if(!mode.isEmpty()&&!mode.equals("NONE")){
    EncryptionConfig ec=new EncryptionConfig();
    if(mode.equals("AES_256_GCM2"))ec.encryptionMode=EncryptionConfig.EncryptionMode.AES_256_GCM2;
    else if(mode.equals("AES_128_GCM2"))ec.encryptionMode=EncryptionConfig.EncryptionMode.AES_128_GCM2;
    else throw new IOException("Nicht unterstützte Kamera-Verschlüsselung");
    ec.encryptionKey=s.getString("encryption_key");byte[] salt=android.util.Base64.decode(s.getString("encryption_kdf_salt"),android.util.Base64.DEFAULT);
    if(salt.length!=32||ec.encryptionKey.isEmpty())throw new IOException("Ungültige Verschlüsselungsdaten");
    System.arraycopy(salt,0,ec.encryptionKdfSalt,0,32);java.util.Arrays.fill(salt,(byte)0);
    if(engine.enableEncryption(true,ec)!=0)throw new IOException("Kamera-Verschlüsselung fehlgeschlagen");
   }
   ChannelMediaOptions o=new ChannelMediaOptions();o.channelProfile=Constants.CHANNEL_PROFILE_LIVE_BROADCASTING;
   // The vendor web client joins as host; explicitly disable every local publication.
   o.clientRoleType=Constants.CLIENT_ROLE_BROADCASTER;o.publishCameraTrack=false;o.publishMicrophoneTrack=false;o.autoSubscribeAudio=false;o.autoSubscribeVideo=true;
   if(publisher!=0)attach(publisher);
   int rc=engine.joinChannel(token,channel,(int)local,o);if(rc!=0)throw new IOException("RTC-Verbindungsfehler "+rc);
   status.setText("Videoverbindung wird aufgebaut …");timer.postDelayed(timeout,30000);
  }catch(Exception|LinkageError e){error("Kamera konnte nicht gestartet werden. Sitzung und Gerät prüfen.");release();}
 }
 private void attach(int uid){if(engine==null||closed||uid==0)return;frame.removeAllViews();SurfaceView v=new SurfaceView(host);frame.addView(v,new FrameLayout.LayoutParams(-1,-1));engine.setupRemoteVideo(new VideoCanvas(v,VideoCanvas.RENDER_MODE_FIT,uid));}
 void dismiss(){if(!closed)dialog.dismiss();}
 private void release(){if(engine!=null){try{engine.leaveChannel();}catch(Exception ignored){}engine=null;try{RtcEngine.destroy();}catch(Exception ignored){}}}
 private void close(){if(closed)return;closed=true;timer.removeCallbacksAndMessages(null);release();}
}