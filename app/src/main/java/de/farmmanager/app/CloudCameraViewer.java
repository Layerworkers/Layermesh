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
 private final FrameLayout overlayRoot;
 private final LinearLayout panel;
 private final Runnable onClosed;
 private final Button fullButton;
 private boolean fullscreen;
 private int left,top,width,height; private boolean visible;
 private final TextView status;
 private final FrameLayout frame;
 private final Handler timer=new Handler(Looper.getMainLooper());
 private RtcEngine engine;
 private boolean closed,received;
 private int publisher;
 private final Runnable timeout=this::onTimeout;
 private void onTimeout(){if(!closed&&!received)status.setText("Noch kein Kamerabild. Andere Kameraansicht schließen und erneut öffnen.");}
 CloudCameraViewer(Activity a,FrameLayout overlayRoot,String name,Runnable onClosed){
  host=a;this.overlayRoot=overlayRoot;this.onClosed=onClosed;
  panel=new LinearLayout(a);panel.setOrientation(1);panel.setBackgroundColor(0xff11191d);panel.setElevation(dp(8));panel.setVisibility(View.INVISIBLE);
  LinearLayout bar=new LinearLayout(a);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(6),0,dp(6),0);
  TextView title=new TextView(a);title.setText(name+" · Kamera");title.setTextColor(Color.WHITE);title.setTextSize(13);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
  bar.addView(title,new LinearLayout.LayoutParams(0,dp(36),1));title.setGravity(Gravity.CENTER_VERTICAL);
  fullButton=new Button(a);fullButton.setText("⛶");fullButton.setContentDescription("Vollbild");fullButton.setMinWidth(0);fullButton.setMinimumWidth(0);fullButton.setPadding(0,0,0,0);fullButton.setOnClickListener(v->toggleFullscreen());
  Button closeButton=new Button(a);closeButton.setText("×");closeButton.setContentDescription("Kamera schließen");closeButton.setMinWidth(0);closeButton.setMinimumWidth(0);closeButton.setPadding(0,0,0,0);closeButton.setOnClickListener(v->dismiss());
  bar.addView(fullButton,new LinearLayout.LayoutParams(dp(42),dp(40)));bar.addView(closeButton,new LinearLayout.LayoutParams(dp(42),dp(40)));panel.addView(bar);
  frame=new FrameLayout(a);frame.setBackgroundColor(Color.BLACK);panel.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
  status=new TextView(a);status.setPadding(dp(9),dp(6),dp(9),dp(7));status.setTextSize(11);status.setMaxLines(3);status.setTextColor(Color.WHITE);status.setText("Kamerasitzung wird angefordert …");panel.addView(status);
  overlayRoot.addView(panel,new FrameLayout.LayoutParams(1,1));
 }
 private int dp(float v){return Math.round(v*host.getResources().getDisplayMetrics().density);}
 void position(int l,int t,int w,int h,boolean show){if(left==l&&top==t&&width==w&&height==h&&visible==show)return;left=l;top=t;width=w;height=h;visible=show;layout();}
 private void layout(){if(closed)return;FrameLayout.LayoutParams p;
  if(fullscreen){p=new FrameLayout.LayoutParams(-1,-1);panel.setVisibility(View.VISIBLE);}
  else{p=new FrameLayout.LayoutParams(Math.max(1,width),Math.max(1,height));p.leftMargin=left;p.topMargin=top;panel.setVisibility(visible?View.VISIBLE:View.INVISIBLE);}
  panel.setLayoutParams(p);
 }
 private void toggleFullscreen(){fullscreen=!fullscreen;fullButton.setText(fullscreen?"↙":"⛶");fullButton.setContentDescription(fullscreen?"Vollbild verlassen":"Vollbild");layout();}
 boolean back(){if(fullscreen){toggleFullscreen();return true;}return false;}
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
 private void attach(int uid){if(engine==null||closed||uid==0)return;frame.removeAllViews();TextureView v=new TextureView(host);frame.addView(v,new FrameLayout.LayoutParams(-1,-1));engine.setupRemoteVideo(new VideoCanvas(v,VideoCanvas.RENDER_MODE_FIT,uid));}
 void dismiss(){if(closed)return;close();overlayRoot.removeView(panel);onClosed.run();}
 private void release(){if(engine!=null){try{engine.leaveChannel();}catch(Exception ignored){}engine=null;try{RtcEngine.destroy();}catch(Exception ignored){}}}
 private void close(){if(closed)return;closed=true;timer.removeCallbacksAndMessages(null);release();}
}