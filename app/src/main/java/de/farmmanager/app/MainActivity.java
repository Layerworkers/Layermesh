package de.farmmanager.app;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.nfc.*;
import android.nfc.tech.*;
import android.os.Bundle;
import android.print.PrintManager;
import android.webkit.*;
import com.google.zxing.integration.android.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class MainActivity extends Activity {
 static final String HOME="file:///android_asset/index.html";
 WebView web, printWeb; android.widget.FrameLayout overlayRoot; String cameraId=""; static final int SCAN=44; NfcAdapter nfc; volatile String writeId; volatile boolean reading;
 ValueCallback<Uri[]> chooser; byte[] pendingExport; static final int PICK=42,SAVE=43;
 CloudReader cloud; boolean busy; int generation;
 @Override public void onCreate(Bundle b){
  super.onCreate(b);overlayRoot=new android.widget.FrameLayout(this);web=new WebView(this);overlayRoot.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));setContentView(overlayRoot);
  WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(true);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !HOME.equals(r.getUrl().toString());}
   @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){String a=r.getUrl().getScheme();if("http".equalsIgnoreCase(a)||"https".equalsIgnoreCase(a))return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));return null;}
  });
  web.setWebChromeClient(new WebChromeClient(){@Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> cb,FileChooserParams p){if(chooser!=null)chooser.onReceiveValue(null);chooser=cb;try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),PICK);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;}return true;}});
  web.addJavascriptInterface(new Bridge(),"FarmAndroid");nfc=NfcAdapter.getDefaultAdapter(this);web.loadUrl(HOME);
 }
 void js(String s){runOnUiThread(()->web.evaluateJavascript(s,null));}
 void notice(String s){js("notify("+JSONObject.quote(s)+")");}
 void scanned(String value,String serial){js("go('scanner');findScan("+JSONObject.quote(value)+","+JSONObject.quote(serial)+")");}
 void stopNfc(){reading=false;writeId=null;if(nfc!=null)try{nfc.disableReaderMode(this);}catch(Exception ignored){}}
 void arm(String id){if(nfc==null||!nfc.isEnabled()){notice("NFC fehlt oder ist ausgeschaltet.");return;}stopNfc();writeId=id;reading=true;nfc.enableReaderMode(this,this::tag,NfcAdapter.FLAG_READER_NFC_A|NfcAdapter.FLAG_READER_NFC_B|NfcAdapter.FLAG_READER_NFC_F|NfcAdapter.FLAG_READER_NFC_V,null);notice(id==null?"NFC bereit: Rolle ans Handy halten.":"Eigenen NFC-Tag ans Handy halten.");}
 void tag(Tag tag){if(!reading)return;String id=writeId;try{Ndef d=Ndef.get(tag);
  if(id!=null){NdefMessage m=new NdefMessage(new NdefRecord[]{NdefRecord.createTextRecord("de",id)});if(d!=null){d.connect();try{if(!d.isWritable()||d.getMaxSize()<m.toByteArray().length)throw new IOException("Tag gesperrt oder zu klein");d.writeNdefMessage(m);}finally{d.close();}}else{NdefFormatable f=NdefFormatable.get(tag);if(f==null)throw new IOException("Tag nicht NDEF-kompatibel");f.connect();try{f.format(m);}finally{f.close();}}notice("NFC-Tag beschrieben: "+id);}
  else{String value="";if(d!=null){d.connect();try{NdefMessage m=d.getNdefMessage();if(m!=null)for(NdefRecord r:m.getRecords()){if(r.getTnf()==NdefRecord.TNF_WELL_KNOWN&&Arrays.equals(r.getType(),NdefRecord.RTD_TEXT)){byte[] p=r.getPayload();if(p.length>0){int lang=p[0]&63;if(p.length>=1+lang){value=new String(p,1+lang,p.length-1-lang,(p[0]&128)==0?StandardCharsets.UTF_8:StandardCharsets.UTF_16);break;}}}}}finally{d.close();}}
   StringBuilder h=new StringBuilder();for(byte b:tag.getId())h.append(String.format(Locale.ROOT,"%02X",b&255));scanned(value,h.toString());}
 }catch(Exception e){notice("NFC fehlgeschlagen: "+e.getMessage());}finally{runOnUiThread(this::stopNfc);}}
 @Override protected void onPause(){foreground=false;cloudTimer.removeCallbacks(poll);stopNfc();if(cameraViewer!=null)cameraViewer.dismiss();super.onPause();}
 @Override public void onBackPressed(){if(cameraViewer!=null){if(!cameraViewer.back())cameraViewer.dismiss();return;}js("if(document.querySelector('dialog').open){document.querySelector('dialog').close()}else{go('dashboard')}");}
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(requestCode==SCAN){if(resultCode==RESULT_OK&&data!=null){String result=data.getStringExtra("code");if(result!=null&&!result.isEmpty())scanned(result,"");}else if(data!=null&&data.getStringExtra("error")!=null)notice(data.getStringExtra("error"));return;}IntentResult q=IntentIntegrator.parseActivityResult(requestCode,resultCode,data);if(q!=null){if(q.getContents()!=null)scanned(q.getContents(),"");return;}if(requestCode==PICK&&chooser!=null){chooser.onReceiveValue(resultCode==RESULT_OK&&data!=null&&data.getData()!=null?new Uri[]{data.getData()}:null);chooser=null;}if(requestCode==SAVE){byte[] b=pendingExport;pendingExport=null;if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null&&b!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();out.write(b);notice("Datei gespeichert.");}catch(Exception e){notice("Datei konnte nicht gespeichert werden.");}}}}
 void external(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){notice("Keine geeignete App verfügbar.");}}
 void official(){try{Intent i=getPackageManager().getLaunchIntentForPackage("ac.cloud.com");if(i!=null){startActivity(i);return;}}catch(Exception ignored){}external("https://play.google.com/store/apps/details?id=ac.cloud.com");}
 android.widget.EditText field(android.widget.LinearLayout box,String hint,boolean secret){android.widget.EditText e=new android.widget.EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(secret?android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD:android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);box.addView(e);return e;}
 void configure(){android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);box.setPadding(35,12,35,12);android.widget.TextView help=new android.widget.TextView(this);help.setText("Nur autorisierte API-Daten, kein Kontopasswort. Speicherung nur im Arbeitsspeicher.");box.addView(help);android.widget.EditText a=field(box,"App-ID",false),b=field(box,"App-Schlüssel",true),t=field(box,"Web-Token",true);AlertDialog d=new AlertDialog.Builder(this).setTitle("Cloud-Entwicklermodus").setView(box).setNegativeButton("Abbrechen",null).setPositiveButton("Verbinden",null).create();d.setOnShowListener(v->{d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String aa=a.getText().toString().trim(),bb=b.getText().toString().trim(),tt=t.getText().toString().trim();if(!aa.matches("[A-Za-z0-9]{32}")||!bb.matches("[A-Za-z0-9]{32}")||tt.length()<20||tt.length()>10000||tt.matches("(?s).*\\s.*")){t.setError("API-Daten prüfen");return;}cloud=new CloudReader(aa,bb,tt);generation++;busy=false;a.setText("");b.setText("");t.setText("");d.dismiss();refresh(true);});});d.show();}
 void refresh(boolean verify){if(cloud==null){loginCloud();return;}if(busy)return;busy=true;CloudReader c=cloud;int g=generation;js("cloudLoading()");new Thread(()->{try{org.json.JSONArray rows=c.read(verify);runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudResult("+JSONObject.quote(rows.toString())+")");scheduleCloud();});}catch(Exception e){runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudFailure("+JSONObject.quote("Cloud-Abfrage fehlgeschlagen. API-Freigabe, Zugangsdaten und Internet prüfen.")+")");});}},"FarmCloud").start();}

 private CloudCameraViewer cameraViewer;
 private Dialog loginDialog; private WebView loginWeb;
 private final android.os.Handler cloudTimer=new android.os.Handler(android.os.Looper.getMainLooper());
 private boolean foreground;
 private final Runnable poll=new Runnable(){public void run(){if(foreground&&cloud!=null){refresh(false);cloudTimer.postDelayed(this,60000);}}};
 private void scheduleCloud(){cloudTimer.removeCallbacks(poll);if(foreground&&cloud!=null)cloudTimer.postDelayed(poll,60000);}
 private boolean vendorUrl(Uri u){String h=u.getHost();return "https".equals(u.getScheme())&&u.getUserInfo()==null&&("cloud-universe.anycubic.com".equals(h)||"uc.makeronline.com".equals(h)||"makeronline.com".equals(h)||"www.makeronline.com".equals(h));}
 private void loginCloud(){
  if(loginDialog!=null)return;
  stopNfc();Dialog d=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);loginDialog=d;
  android.widget.LinearLayout root=new android.widget.LinearLayout(this);root.setOrientation(1);
  android.widget.TextView msg=new android.widget.TextView(this);msg.setPadding(20,14,20,14);msg.setText("Offizielle Anycubic-Anmeldung. Nach dem Login auf „Drucker übernehmen“ tippen. FarmManager liest nur den freigegebenen Sitzungstoken.");
  root.addView(msg);
  android.widget.LinearLayout bar=new android.widget.LinearLayout(this);
  android.widget.Button cancel=new android.widget.Button(this);cancel.setText("Schließen");cancel.setOnClickListener(v->d.dismiss());bar.addView(cancel);
  android.widget.Button take=new android.widget.Button(this);take.setText("Drucker übernehmen");bar.addView(take,new android.widget.LinearLayout.LayoutParams(0,-2,1));root.addView(bar);
  WebView w=new WebView(this);loginWeb=w;root.addView(w,new android.widget.LinearLayout.LayoutParams(-1,0,1));
  WebSettings st=w.getSettings();st.setJavaScriptEnabled(true);st.setDomStorageEnabled(true);st.setAllowFileAccess(false);st.setAllowContentAccess(false);st.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  android.webkit.CookieManager.getInstance().setAcceptCookie(true);
  w.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){if(!r.isForMainFrame())return false;if(vendorUrl(r.getUrl()))return false;msg.setText("Diese externe Anmeldeseite wird nicht eingebettet. Bitte die Anycubic-Anmeldung mit E-Mail verwenden.");return true;}});
  take.setOnClickListener(v->{
   Uri u=Uri.parse(w.getUrl()==null?"":w.getUrl());if(!"https".equals(u.getScheme())||!"cloud-universe.anycubic.com".equals(u.getHost())){msg.setText("Bitte erst vollständig anmelden und zur Anycubic-Cloud-Seite zurückkehren.");return;}
   w.evaluateJavascript("(function(){try{return localStorage.getItem('XX-Token')||''}catch(e){return ''}})()",raw->{
    try{Object val=new org.json.JSONTokener(raw).nextValue();if(!(val instanceof String))throw new Exception();String token=((String)val).trim();if(token.length()<20||token.length()>10000||token.matches("(?s).*\\s.*"))throw new Exception();d.dismiss();connectBrowserToken(token);}
    catch(Exception e){msg.setText("Noch kein Cloud-Sitzungstoken gefunden. Bitte den Login abschließen und erneut tippen.");}
   });
  });
  d.setContentView(root);d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
  d.setOnDismissListener(x->{loginDialog=null;loginWeb=null;w.stopLoading();w.destroy();});d.show();d.getWindow().setLayout(-1,-1);w.loadUrl("https://cloud-universe.anycubic.com/file");
 }
 private void connectBrowserToken(String token){
  int g=++generation;busy=true;cloud=null;js("cloudLoading()");new Thread(()->{
   try{CloudReader c=CloudReader.fromBrowserToken(token);org.json.JSONArray rows=c.read(true);runOnUiThread(()->{if(g!=generation)return;cloud=c;busy=false;js("cloudResult("+JSONObject.quote(rows.toString())+")");scheduleCloud();});}
   catch(Exception e){runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudFailure("+JSONObject.quote("Anmeldung oder öffentliche Anycubic-Web-Konfiguration nicht nutzbar. Erneut anmelden oder autorisierte API-Daten verwenden.")+")");});}
  },"FarmLogin").start();
 }
 private void cloudCamera(String id){
  if(cloud==null){notice("Zuerst Anycubic Cloud verbinden.");loginCloud();return;}
  if(id==null||!id.matches("[0-9]{1,19}")){notice("Drucker zuerst aus der Cloud übernehmen.");return;}
  if(cameraViewer!=null)cameraViewer.dismiss();CloudReader c=cloud;int g=generation;
  cameraId=id;
  CloudCameraViewer viewer=new CloudCameraViewer(this,overlayRoot,"Anycubic",()->{cameraViewer=null;cameraId="";js("cameraClosed("+JSONObject.quote(id)+")");});cameraViewer=viewer;
  new Thread(()->{try{JSONObject session=c.openCamera(id);runOnUiThread(()->{if(g==generation&&viewer.active())viewer.start(session);});}
   catch(Exception e){String msg=e instanceof IOException?e.getMessage():"Kamerasitzung konnte nicht angefordert werden.";runOnUiThread(()->viewer.error(msg==null?"Keine Kamera-Sitzung.":msg));}},"FarmCamera").start();
 }
 private boolean lightBusy;
 private void light(String id,boolean on){
  if(cloud==null){notice("Zuerst Anycubic Cloud verbinden.");return;}
  if(lightBusy){notice("Bitte vorherigen Lichtbefehl abwarten.");return;}
  CloudReader c=cloud;int g=generation;lightBusy=true;
  new Thread(()->{try{c.setLight(id,on);runOnUiThread(()->{lightBusy=false;if(g==generation)notice("Lichtbefehl "+(on?"Ein":"Aus")+" gesendet. Rückmeldung vom Drucker nicht verfügbar.");});}
   catch(Exception e){runOnUiThread(()->{lightBusy=false;if(g==generation)notice("Lichtbefehl fehlgeschlagen oder vom Modell nicht unterstützt.");});}},"FarmLight").start();
 }
 @Override protected void onResume(){super.onResume();foreground=true;scheduleCloud();}
 @Override protected void onDestroy(){foreground=false;cloudTimer.removeCallbacksAndMessages(null);generation++;if(cameraViewer!=null)cameraViewer.dismiss();if(loginDialog!=null)loginDialog.dismiss();super.onDestroy();}

 public class Bridge{
 @JavascriptInterface public void loginCloud(){runOnUiThread(MainActivity.this::loginCloud);}
 @JavascriptInterface public void cloudCamera(String id){runOnUiThread(()->MainActivity.this.cloudCamera(id));}
 @JavascriptInterface public void closeCloudCamera(){runOnUiThread(()->{if(cameraViewer!=null)cameraViewer.dismiss();});}
 @JavascriptInterface public void positionCamera(String id,double x,double y,double w,double h,double scale,boolean show){runOnUiThread(()->{
  if(cameraViewer==null||!cameraId.equals(id)||!Double.isFinite(scale)||scale<0.5||scale>8)return;
  if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(w)||!Double.isFinite(h)||w<0||h<0||w>3000||h>3000||Math.abs(x)>10000||Math.abs(y)>10000)return;
  cameraViewer.position((int)Math.round(x*scale),(int)Math.round(y*scale),(int)Math.round(w*scale),(int)Math.round(h*scale),show);
 });}
 @JavascriptInterface public void setPrinterLight(String id,boolean on){runOnUiThread(()->light(id,on));}
 @JavascriptInterface public void configureCloud(){runOnUiThread(MainActivity.this::configure);}
 @JavascriptInterface public void refreshCloud(){runOnUiThread(()->refresh(false));}
 @JavascriptInterface public void disconnectCloud(){runOnUiThread(()->{generation++;busy=false;cloud=null;cloudTimer.removeCallbacks(poll);if(cameraViewer!=null)cameraViewer.dismiss();android.webkit.CookieManager.getInstance().removeAllCookies(null);android.webkit.WebStorage.getInstance().deleteOrigin("https://cloud-universe.anycubic.com");android.webkit.WebStorage.getInstance().deleteOrigin("https://uc.makeronline.com");js("cloudDisconnected()");});}
 @JavascriptInterface public void openOfficialApp(){runOnUiThread(MainActivity.this::official);}
 @JavascriptInterface public void openCloud(){runOnUiThread(()->external("https://cloud-universe.anycubic.com/"));}
 @JavascriptInterface public void openCamera(String url){runOnUiThread(()->{try{Uri u=Uri.parse(url);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null)throw new IllegalArgumentException();new AlertDialog.Builder(MainActivity.this).setTitle("Kameralink öffnen").setMessage(u.getHost()+" – externe App").setNegativeButton("Abbrechen",null).setPositiveButton("Öffnen",(d,w)->external(url)).show();}catch(Exception e){notice("Gültige HTTPS-Adresse erforderlich.");}});}
 @JavascriptInterface public void readNfc(){runOnUiThread(()->arm(null));}
 @JavascriptInterface public void writeNfc(String id){if(id==null||!id.matches("FM-[0-9]+"))return;runOnUiThread(()->new AlertDialog.Builder(MainActivity.this).setTitle("NFC beschreiben").setMessage("Nur eigenen Tag verwenden. Vorhandene Daten werden überschrieben. "+id).setNegativeButton("Abbrechen",null).setPositiveButton("Weiter",(d,w)->arm(id)).show());}
 @JavascriptInterface public void stopNfc(){runOnUiThread(MainActivity.this::stopNfc);}
 @JavascriptInterface public void scanQr(){runOnUiThread(()->{try{if(cameraViewer!=null)cameraViewer.dismiss();startActivityForResult(new Intent(MainActivity.this,ScannerActivity.class),SCAN);}catch(Exception e){notice("Kamera konnte nicht geöffnet werden.");}});}
 @JavascriptInterface public void printLabels(String h){if(h==null||h.length()>5000000)return;runOnUiThread(()->{try{printWeb=new WebView(MainActivity.this);printWeb.getSettings().setJavaScriptEnabled(false);printWeb.getSettings().setBlockNetworkLoads(true);printWeb.getSettings().setAllowFileAccess(false);printWeb.getSettings().setAllowContentAccess(false);printWeb.setWebViewClient(new WebViewClient(){boolean done;@Override public void onPageFinished(WebView v,String u){if(done)return;done=true;PrintManager p=(PrintManager)getSystemService(PRINT_SERVICE);p.print("FarmManager Etiketten",v.createPrintDocumentAdapter("FarmManager Etiketten"),null);}});printWeb.loadDataWithBaseURL(null,h,"text/html","UTF-8",null);}catch(Exception e){notice("Druckdienst nicht verfügbar.");}});}
 @JavascriptInterface public void saveFile(String name,String value,String type){if(name==null||value==null||value.length()>5000000||!name.matches("[a-zA-Z0-9_.-]{1,100}"))return;runOnUiThread(()->{pendingExport=value.getBytes(StandardCharsets.UTF_8);try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/svg+xml".equals(type)?type:"application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);}catch(Exception e){pendingExport=null;notice("Datei-Dialog nicht verfügbar.");}});}
 }
}