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
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class MainActivity extends Activity {
 static final String HOME="file:///android_asset/index.html";
 WebView web, printWeb; SecureStore secrets; ThermalPrinter thermal; private volatile boolean pageReady; private long lastNfcAt; private String lastNfcSerial=""; private android.content.BroadcastReceiver nfcReceiver; android.widget.FrameLayout overlayRoot; String cameraId=""; static final int SCAN=44; NfcAdapter nfc; volatile String writeId; volatile boolean reading;
 ValueCallback<Uri[]> chooser; byte[] pendingExport; static final int PICK=42,SAVE=43,BACKUP_PICK=45;
 CloudReader cloud; boolean busy; volatile int generation;
 @Override public void onCreate(Bundle b){
  super.onCreate(b);secrets=new SecureStore(this);thermal=new ThermalPrinter(this);overlayRoot=new android.widget.FrameLayout(this);web=new WebView(this);overlayRoot.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));setContentView(overlayRoot);
  WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(true);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !HOME.equals(r.getUrl().toString());}
   @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){String a=r.getUrl().getScheme();if("GET".equals(r.getMethod())&&!CloudPrint.thumbnailUrl(r.getUrl().toString()).isEmpty())return modelThumbnail(r.getUrl().toString());if("http".equalsIgnoreCase(a)||"https".equalsIgnoreCase(a))return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));return null;}
  });
  web.setWebChromeClient(new WebChromeClient(){@Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> cb,FileChooserParams p){if(chooser!=null)chooser.onReceiveValue(null);chooser=cb;try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),PICK);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;}return true;}});
  web.addJavascriptInterface(new Bridge(),"FarmAndroid");nfc=NfcAdapter.getDefaultAdapter(this);web.loadUrl(HOME);
  nfcReceiver=new android.content.BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(foreground&&loginDialog==null)enableNfc(false);}};
  android.content.IntentFilter filter=new android.content.IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED);if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(nfcReceiver,filter,Context.RECEIVER_EXPORTED);else registerReceiver(nfcReceiver,filter);
 }
 private WebResourceResponse modelThumbnail(String url){
  java.net.HttpURLConnection c=null;
  try{
   c=(java.net.HttpURLConnection)new java.net.URL(url).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);
   c.setRequestProperty("Accept","image/png,image/jpeg,image/webp");String type=c.getContentType();
   if(c.getResponseCode()!=200||type==null||!Arrays.asList("image/png","image/jpeg","image/webp").contains(type.toLowerCase(java.util.Locale.ROOT))||c.getContentLength()>1500000)throw new IOException();
   ByteArrayOutputStream data=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(data.size()+n>1500000)throw new IOException();data.write(b,0,n);}}
   return new WebResourceResponse(type,null,new ByteArrayInputStream(data.toByteArray()));
  }catch(Exception e){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}finally{if(c!=null)c.disconnect();}
 }
 void js(String s){runOnUiThread(()->web.evaluateJavascript(s,null));}
 void notice(String s){js("notify("+JSONObject.quote(s)+")");}
 void scanned(String value,String serial){js("go('scanner');findScan("+JSONObject.quote(value)+","+JSONObject.quote(serial)+")");}
 void stopNfc(){reading=false;writeId=null;if(nfc!=null)try{nfc.disableReaderMode(this);}catch(Exception ignored){}}
 void enableNfc(boolean announce){
    if(nfc==null||!nfc.isEnabled()){
        reading=false;if(announce)notice("NFC ist ausgeschaltet oder nicht verfügbar.");return;
    }
    if(!foreground||loginDialog!=null)return;
    try{
        android.os.Bundle options=new android.os.Bundle();options.putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY,250);
        nfc.enableReaderMode(this,this::tag,NfcAdapter.FLAG_READER_NFC_A|NfcAdapter.FLAG_READER_NFC_B|NfcAdapter.FLAG_READER_NFC_F|NfcAdapter.FLAG_READER_NFC_V|NfcAdapter.FLAG_READER_NFC_BARCODE,options);
        reading=true;if(announce)notice("NFC aktiv. Halte die Rolle an die Rückseite des Handys.");
    }catch(Exception e){reading=false;if(announce)notice("NFC konnte nicht aktiviert werden.");}
 }
 void arm(String id){writeId=id;enableNfc(false);if(!reading){writeId=null;notice("NFC zuerst in Android aktivieren.");return;}
    notice(id==null?"NFC bereit.":"Eigenen, beschreibbaren Tag ans Handy halten.");
    if(id!=null)cloudTimer.postDelayed(()->{if(id.equals(writeId)){writeId=null;notice("NFC-Schreibmodus beendet.");}},20000);
 }
 private String tagSerial(Tag tag){StringBuilder h=new StringBuilder();byte[] uid=tag.getId();if(uid!=null)for(byte b:uid)h.append(String.format(Locale.ROOT,"%02X",b&255));return h.toString();}
 private String ndefValue(NdefMessage m){
    if(m==null)return "";for(NdefRecord r:m.getRecords()){
      if(r.getTnf()==NdefRecord.TNF_WELL_KNOWN&&Arrays.equals(r.getType(),NdefRecord.RTD_TEXT)){
        byte[] p=r.getPayload();if(p.length>0){int lang=p[0]&63;if(p.length>=1+lang)return new String(p,1+lang,p.length-1-lang,(p[0]&128)==0?StandardCharsets.UTF_8:StandardCharsets.UTF_16);}
      }
      Uri u=r.toUri();if(u!=null)return u.toString();
    }return "";
 }
 synchronized void tag(Tag tag){
    if(!reading||!foreground||!pageReady)return;
    String serial=tagSerial(tag),id=writeId;long now=android.os.SystemClock.elapsedRealtime();
    if(id==null&&serial.equals(lastNfcSerial)&&now-lastNfcAt<2500)return;
    lastNfcSerial=serial;lastNfcAt=now;
    if(id!=null)writeId=null;
    try{
      Ndef d=Ndef.get(tag);
      if(id!=null){
        NdefMessage m=new NdefMessage(new NdefRecord[]{NdefRecord.createTextRecord("de",id)});
        if(d!=null){d.connect();try{if(!d.isWritable()||d.getMaxSize()<m.toByteArray().length)throw new IOException("Tag ist gesperrt oder zu klein");d.writeNdefMessage(m);}finally{d.close();}}
        else{NdefFormatable f=NdefFormatable.get(tag);if(f==null)throw new IOException("Tag nicht NDEF-kompatibel. Nur UID-Zuordnung möglich.");f.connect();try{f.format(m);}finally{f.close();}}
        js("nfcWritten("+JSONObject.quote(id)+","+JSONObject.quote(serial)+")");
      }else{
        String value="";
        if(d!=null){try{NdefMessage m=d.getCachedNdefMessage();if(m==null){d.connect();try{m=d.getNdefMessage();}finally{d.close();}}value=ndefValue(m);}catch(Exception ignored){/* UID remains usable */}}
        if(value.length()>4096)value=value.substring(0,4096);
        if(cameraViewer!=null)runOnUiThread(()->{if(cameraViewer!=null)cameraViewer.dismiss();});
        js("handleNfc("+JSONObject.quote(value)+","+JSONObject.quote(serial)+")");
      }
    }catch(Exception e){notice("NFC: "+(e.getMessage()==null?"Tag erneut anhalten.":e.getMessage()));}
 }
 @Override protected void onPause(){foreground=false;PrintWatchService.appVisible=false;cloudTimer.removeCallbacks(poll);stopNfc();if(cameraViewer!=null)cameraViewer.dismiss();super.onPause();}
 @Override public void onBackPressed(){if(cameraViewer!=null){if(!cameraViewer.back())cameraViewer.dismiss();return;}js("if(document.querySelector('dialog').open){document.querySelector('dialog').close()}else{go('dashboard')}");}
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(requestCode==BACKUP_PICK){if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null)readBackup(data.getData());return;}if(requestCode==SCAN){if(resultCode==RESULT_OK&&data!=null){String result=data.getStringExtra("code");if(result!=null&&!result.isEmpty())scanned(result,"");}else if(data!=null&&data.getStringExtra("error")!=null)notice(data.getStringExtra("error"));return;}IntentResult q=IntentIntegrator.parseActivityResult(requestCode,resultCode,data);if(q!=null){if(q.getContents()!=null)scanned(q.getContents(),"");return;}if(requestCode==PICK&&chooser!=null){chooser.onReceiveValue(resultCode==RESULT_OK&&data!=null&&data.getData()!=null?new Uri[]{data.getData()}:null);chooser=null;}if(requestCode==SAVE){byte[] b=pendingExport;pendingExport=null;if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null&&b!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException();out.write(b);notice("Datei gespeichert.");}catch(Exception e){notice("Datei konnte nicht gespeichert werden.");}}}}

 private static int spoolCount(String raw){
  try{JSONObject d=new JSONObject(raw);JSONArray a=d.optJSONArray("spools");return a!=null&&d.optJSONArray("printers")!=null&&d.optJSONArray("jobs")!=null?a.length():-1;}catch(Exception e){return -1;}
 }
 private synchronized boolean persistState(String data){
  if(data==null||data.length()>5000000||spoolCount(data)<0)return false;
  try{
   SharedPreferences prefs=getSharedPreferences("farm_data",MODE_PRIVATE);
   String old=prefs.getString("state","");if(data.equals(old))return true;
   SharedPreferences.Editor edit=prefs.edit();
   int oldCount=spoolCount(old),newCount=spoolCount(data);
   if(oldCount>=0){edit.putString("previous_state",old);if(oldCount>newCount){String recovery=prefs.getString("recovery_state","");if(oldCount>=spoolCount(recovery))edit.putString("recovery_state",old);}}
   return edit.putString("state",data).commit();
  }catch(Exception e){return false;}
 }
 private synchronized boolean preserveState(String data){
  if(data==null||data.length()>5000000||spoolCount(data)<0)return false;
  try{SharedPreferences p=getSharedPreferences("farm_data",MODE_PRIVATE);String old=p.getString("recovery_state","");if(spoolCount(data)<spoolCount(old))return true;return p.edit().putString("recovery_state",data).commit();}catch(Exception e){return false;}
 }
 private void readBackup(Uri uri){
  new Thread(()->{
   try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
    if(in==null)throw new IOException("Datei nicht lesbar.");
    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>5000000)throw new IOException("Sicherung zu groß.");out.write(buf,0,n);}
    String raw=out.toString("UTF-8");if(raw.startsWith("\ufeff"))raw=raw.substring(1);
    JSONObject data=new JSONObject(raw);if(data.optJSONArray("spools")==null)throw new IOException("Keine Filamentrollen-Liste gefunden.");
    if(!getSharedPreferences("farm_data",MODE_PRIVATE).edit().putString("pending_import",raw).commit())throw new IOException("Datei konnte nicht zwischengespeichert werden.");
    runOnUiThread(()->{if(pageReady)js("showPendingBackup()");});
   }catch(Exception e){runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Sicherung nicht geladen").setMessage(e.getMessage()==null?"Datei konnte nicht gelesen werden.":e.getMessage()).setPositiveButton("OK",null).show());}
  },"MeshBackupRead").start();
 }

 void external(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){notice("Keine geeignete App verfügbar.");}}
 void official(){try{Intent i=getPackageManager().getLaunchIntentForPackage("ac.cloud.com");if(i!=null){startActivity(i);return;}}catch(Exception ignored){}external("https://play.google.com/store/apps/details?id=ac.cloud.com");}
 android.widget.EditText field(android.widget.LinearLayout box,String hint,boolean secret){android.widget.EditText e=new android.widget.EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(secret?android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD:android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);box.addView(e);return e;}
 void configure(){android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);box.setPadding(35,12,35,12);android.widget.TextView help=new android.widget.TextView(this);help.setText("Nur autorisierte API-Daten, kein Kontopasswort. Verschlüsselte Speicherung auf diesem Gerät.");box.addView(help);android.widget.EditText a=field(box,"App-ID",false),b=field(box,"App-Schlüssel",true),t=field(box,"Web-Token",true);AlertDialog d=new AlertDialog.Builder(this).setTitle("Cloud-Entwicklermodus").setView(box).setNegativeButton("Abbrechen",null).setPositiveButton("Verbinden",null).create();d.setOnShowListener(v->{d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String aa=a.getText().toString().trim(),bb=b.getText().toString().trim(),tt=t.getText().toString().trim();if(!aa.matches("[A-Za-z0-9]{32}")||!bb.matches("[A-Za-z0-9]{32}")||tt.length()<20||tt.length()>10000||tt.matches("(?s).*\\s.*")){t.setError("API-Daten prüfen");return;}cloud=new CloudReader(aa,bb,tt);saveManualSession(aa,bb,tt);generation++;busy=false;a.setText("");b.setText("");t.setText("");d.dismiss();refresh(true);});});d.show();}
 void refresh(boolean verify){if(cloud==null){restoreSession(true);return;}if(busy)return;busy=true;CloudReader c=cloud;int g=generation;js("cloudLoading()");new Thread(()->{try{org.json.JSONArray rows=c.read(verify);runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudResult("+JSONObject.quote(rows.toString())+")");scheduleCloud();pollJobs();if(foreground)PrintWatchService.start(MainActivity.this);});}catch(Exception e){runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudFailure("+JSONObject.quote("Anycubic nicht erreichbar oder Sitzung abgelaufen. Erneut aktualisieren oder anmelden.")+")");});}},"FarmCloud").start();}

 private CloudCameraViewer cameraViewer;
 private Dialog loginDialog; private WebView loginWeb;
 private final android.os.Handler cloudTimer=new android.os.Handler(android.os.Looper.getMainLooper());
 private volatile boolean foreground;
 private final Runnable poll=new Runnable(){public void run(){if(foreground&&cloud!=null){refresh(false);cloudTimer.postDelayed(this,30000);}}};
 private void scheduleCloud(){cloudTimer.removeCallbacks(poll);if(foreground&&cloud!=null)cloudTimer.postDelayed(poll,30000);}
 private boolean vendorUrl(Uri u){String h=u.getHost();return "https".equals(u.getScheme())&&u.getUserInfo()==null&&("cloud-universe.anycubic.com".equals(h)||"uc.makeronline.com".equals(h)||"makeronline.com".equals(h)||"www.makeronline.com".equals(h));}
 private void loginCloud(){
  if(loginDialog!=null)return;
  stopNfc();Dialog d=new Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);loginDialog=d;
  android.widget.LinearLayout root=new android.widget.LinearLayout(this);root.setOrientation(1);
  android.widget.TextView msg=new android.widget.TextView(this);msg.setPadding(20,14,20,14);msg.setText("Offizielle Anycubic-Anmeldung. Nach dem Login auf „Drucker übernehmen“ tippen. Layer Mesh liest nur den freigegebenen Sitzungstoken.");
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
    try{Object val=new org.json.JSONTokener(raw).nextValue();if(!(val instanceof String))throw new Exception();String token=((String)val).trim();if(token.length()<20||token.length()>10000||token.matches("(?s).*\\s.*"))throw new Exception();d.dismiss();connectBrowserToken(token,true);}
    catch(Exception e){msg.setText("Noch kein Cloud-Sitzungstoken gefunden. Bitte den Login abschließen und erneut tippen.");}
   });
  });
  d.setContentView(root);d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
  d.setOnDismissListener(x->{loginDialog=null;loginWeb=null;w.stopLoading();w.destroy();enableNfc(false);});d.show();d.getWindow().setLayout(-1,-1);w.loadUrl("https://cloud-universe.anycubic.com/file");
 }
 private volatile String vendorAccount="";
 private long vaultChecked=0;
 private String vaultRecordKey(String id){return "vendor_"+id;}
 private String vaultKey(String id){return "vault_key_"+id;}
 private String vaultRevisionKey(String id){return "vault_revision_"+id;}
 private void clearVendorUi(){PrintWatchService.stop(this);generation++;busy=false;cloud=null;cloudTimer.removeCallbacks(poll);if(cameraViewer!=null)cameraViewer.dismiss();PrintMonitor.reset(MainActivity.this);js("cloudDisconnected()");}
 private void switchVendorAccount(String id)throws Exception{
  if(id.equals(vendorAccount))return;
  String old=vendorAccount;String legacy=secrets.get("anycubic");
  if(!old.isEmpty()&&legacy!=null)secrets.put(vaultRecordKey(old),legacy);
  // Only migrate the pre-upgrade record if the existing inventory explicitly belongs to this account.
  String owner=getSharedPreferences("farm_data",MODE_PRIVATE).getString("inventory_owner","");
  if(old.isEmpty()&&legacy!=null){if(!id.isEmpty()&&id.equals(owner)&&secrets.get(vaultRecordKey(id))==null)secrets.put(vaultRecordKey(id),legacy);else if(owner.isEmpty())secrets.put("vendor_legacy",legacy);}
  vendorAccount=id;vaultChecked=0;secrets.remove("anycubic");
  String local=id.isEmpty()?null:secrets.get(vaultRecordKey(id));
  if(local!=null)secrets.put("anycubic",local);
  runOnUiThread(()->{if(!id.equals(vendorAccount))return;clearVendorUi();if(!id.isEmpty())restoreSession(false);});
 }
 private void storeVendorRecord(String raw)throws Exception{
  String id=vendorAccount;if(id.isEmpty())throw new IOException("Bitte zuerst bei Layer Mesh anmelden.");
  secrets.put(vaultRecordKey(id),raw);secrets.put("anycubic",raw);
  meshExecutor.execute(()->{if(id.equals(vendorAccount))syncVendorVault(true,false);});
 }
 // Only encrypted envelopes cross the Layer Mesh server. No Anycubic token enters JavaScript.
 private void vendorStatus(String id,String message){if(id.equals(vendorAccount))js("vendorSyncStatus("+JSONObject.quote(message)+")");}
 private void syncVendorVault(boolean publish,boolean revoke){
  String id=vendorAccount;if(id.isEmpty())return;
  try{
   String session=secrets.get("layermesh_session"),key=secrets.get(vaultKey(id));
   if(session==null)return;
   if(key==null){vendorStatus(id,"Gemeinsame Anmeldung: Schlüssel fehlt. Einmal bei Layer Mesh ab- und wieder anmelden.");if(publish||revoke)notice("Für die geräteübergreifende Anycubic-Verbindung einmal bei Layer Mesh neu anmelden.");return;}
   if(!publish&&!revoke&&System.currentTimeMillis()-vaultChecked<20000)return;
   vaultChecked=System.currentTimeMillis();
   JSONObject remote=meshHttp("my/vendor-vault","GET",null,session);
   if(!id.equals(vendorAccount))return;
   long revision=remote.getLong("revision");String known=secrets.get(vaultRevisionKey(id));String local=secrets.get(vaultRecordKey(id));
   if(revoke||publish&&local!=null||revision==0&&local!=null){
    Object envelope=revoke?JSONObject.NULL:VendorVault.encrypt(id,key,local);
    JSONObject result=meshHttp("my/vendor-vault","PUT",new JSONObject().put("revision",revision).put("envelope",envelope),session);
    secrets.put(vaultRevisionKey(id),Long.toString(result.getLong("revision")));vendorStatus(id,revoke?"Gemeinsame Sitzung getrennt.":"Gemeinsame Sitzung verschlüsselt gespeichert.");return;
   }
   if(revision==0){vendorStatus(id,"Keine Anycubic-Sitzung im Layer-Mesh-Konto gespeichert.");return;}
   if(Long.toString(revision).equals(known)){vendorStatus(id,remote.isNull("envelope")?"Gemeinsame Sitzung getrennt.":"Gemeinsame Sitzung synchronisiert.");return;}
   if(remote.isNull("envelope")){
    secrets.remove(vaultRecordKey(id));secrets.remove("anycubic");secrets.put(vaultRevisionKey(id),Long.toString(revision));
    vendorStatus(id,"Gemeinsame Sitzung getrennt.");runOnUiThread(()->{if(id.equals(vendorAccount))clearVendorUi();});return;
   }
   String raw=VendorVault.decrypt(id,key,remote.getString("envelope"));JSONObject r=new JSONObject(raw);
   if(r.getString("token").length()<20||!r.getString("app").matches("[A-Za-z0-9]{32}")||!r.getString("secret").matches("[A-Za-z0-9]{32}"))throw new IOException("Sitzungsdaten ungültig.");
   secrets.put(vaultRecordKey(id),raw);secrets.put("anycubic",raw);secrets.put(vaultRevisionKey(id),Long.toString(revision));
   vendorStatus(id,"Gemeinsame Sitzung übernommen; Anycubic wird geprüft.");runOnUiThread(()->{if(id.equals(vendorAccount)){clearVendorUi();restoreSession(false);}});
  }catch(Exception e){vendorStatus(id,"Gemeinsame Sitzung nicht abrufbar. Cloudflare-Worker, Internet oder Layer-Mesh-Anmeldung prüfen.");if(publish||revoke)notice("Gemeinsame Anycubic-Sitzung nicht bestätigt. Server oder Layer-Mesh-Anmeldung prüfen.");}
 }
 private void connectBrowserToken(String token,boolean store){
    int g=++generation;busy=true;cloud=null;js("cloudLoading()");new Thread(()->{
      try{
        CloudReader c=CloudReader.fromBrowserToken(token);org.json.JSONArray rows=c.read(true);
        runOnUiThread(()->{if(g!=generation)return;cloud=c;busy=false;
          if(store)try{JSONObject record=c.sessionRecord("browser");PrintMonitor.reset(MainActivity.this);storeVendorRecord(record.toString());android.webkit.CookieManager.getInstance().flush();}
          catch(Exception e){notice("Anmeldung konnte nicht dauerhaft gespeichert werden.");}
          js("cloudResult("+JSONObject.quote(rows.toString())+")");scheduleCloud();pollJobs();if(foreground)PrintWatchService.start(MainActivity.this);
        });
      }catch(Exception e){runOnUiThread(()->{if(g!=generation)return;busy=false;js("cloudFailure("+JSONObject.quote("Anycubic-Anmeldung oder Verbindung fehlgeschlagen. Gespeicherte Daten bleiben erhalten.")+")");});}
    },"FarmLogin").start();
 }
 private void restoreSession(boolean interactive){
    if(busy)return;
    if(vendorAccount.isEmpty()){if(interactive)notice("Bitte zuerst bei Layer Mesh anmelden.");return;}
    try{
      String saved=secrets.get("anycubic");
      if(saved!=null){
        JSONObject record=new JSONObject(saved);String token=record.getString("token");
        if(record.has("app")&&record.has("secret")){
          cloud=new CloudReader(record.getString("app"),record.getString("secret"),token);generation++;refresh(true);
        }else connectBrowserToken(token,false);
        return;
      }
    }catch(Exception e){notice("Gespeicherte Anmeldung kann nicht gelesen werden. Bitte neu anmelden.");}
    if(interactive)loginCloud();
 }
 private void saveManualSession(String a,String b,String t){
    try{JSONObject r=new JSONObject();r.put("mode","manual");r.put("app",a);r.put("secret",b);r.put("token",t);storeVendorRecord(r.toString());}
    catch(Exception e){notice("Anmeldung konnte nicht dauerhaft gespeichert werden.");}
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
  @Override protected void onResume(){super.onResume();foreground=true;PrintWatchService.appVisible=true;if(cloud!=null){refresh(false);PrintWatchService.start(this);}scheduleCloud();if(pageReady)enableNfc(false);}
 @Override protected void onDestroy(){if(thermal!=null)thermal.close();foreground=false;PrintWatchService.appVisible=false;cloudTimer.removeCallbacksAndMessages(null);generation++;if(nfcReceiver!=null)try{unregisterReceiver(nfcReceiver);}catch(Exception ignored){}if(cameraViewer!=null)cameraViewer.dismiss();if(loginDialog!=null)loginDialog.dismiss();localExecutor.shutdownNow();super.onDestroy();}

 private final java.util.concurrent.ExecutorService localExecutor=java.util.concurrent.Executors.newFixedThreadPool(3);
 private final Set<String> localBusy=new HashSet<>();
 private void configureLocal(String id,String protocol,String address){
    if(!validLocal(id,protocol))return;
    if("bambu".equals(protocol)){configureBambu(id,address);return;}
    try{PrinterAdapters.endpoint(address);}catch(Exception e){notice(e.getMessage());return;}
    android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);box.setPadding(35,12,35,12);
    android.widget.TextView help=new android.widget.TextView(this);help.setText("API-Schlüssel für "+protocol+". Bei HTTP werden Zugangsdaten im lokalen Netzwerk unverschlüsselt übertragen. Nur in einem vertrauenswürdigen WLAN nutzen. HTTPS ist vorzuziehen.");box.addView(help);
    android.widget.EditText key=field(box,"API-Schlüssel (falls erforderlich)",true);
    AlertDialog d=new AlertDialog.Builder(this).setTitle("Druckerverbindung").setView(box).setNegativeButton("Abbrechen",null).setPositiveButton("Speichern",(dlg,w)->{
      try{JSONObject config=new JSONObject();config.put("address",PrinterAdapters.endpoint(address).toString());config.put("protocol",protocol);config.put("key",key.getText().toString().trim());secrets.put("local_"+id,config.toString());localRead(id,protocol,address);}catch(Exception e){notice("API-Schlüssel konnte nicht gespeichert werden.");}
    }).create();d.setOnShowListener(v->d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE));d.show();
 }
 private void configureBambu(String id,String address){
    try{BambuLan.ip(address);}catch(Exception e){notice(e.getMessage());return;}
    android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);box.setPadding(35,12,35,12);
    android.widget.TextView help=new android.widget.TextView(this);help.setText("Drucker im selben vertrauenswürdigen WLAN. LAN-Zugang muss am Drucker erlaubt sein. Seriennummer und LAN-Code am Drucker ablesen. Nur Statusüberwachung.");box.addView(help);
    android.widget.EditText serial=field(box,"Seriennummer",false),access=field(box,"LAN-Zugangscode",true);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Bambu Lab LAN").setView(box).setNegativeButton("Abbrechen",null).setPositiveButton("Zertifikat prüfen",(d,w)->{
       final String sn=serial.getText().toString().trim(),code=access.getText().toString().trim();
       access.setText("");
       try{BambuLan.validate(sn,code,"0".repeat(64));}catch(Exception e){notice(e.getMessage());return;}
       localExecutor.execute(()->{try{
           String pin=BambuLan.probe(address);
           runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Druckerzertifikat bestätigen").setMessage("SHA-256:\n"+pin+"\n\nErste Verbindung: Nur bestätigen, wenn dies dein eigener Drucker im vertrauenswürdigen WLAN ist. Falls verfügbar, Fingerabdruck unabhängig vergleichen. Bei Änderung wird die Verbindung blockiert.").setNegativeButton("Abbrechen",null).setPositiveButton("Zertifikat speichern",(dd,ww)->{
               try{JSONObject c=new JSONObject().put("address",PrinterAdapters.endpoint(address).toString()).put("protocol","bambu").put("serial",sn).put("key",code).put("pin",pin);secrets.put("local_"+id,c.toString());localRead(id,"bambu",address);}catch(Exception e){notice("Verbindung konnte nicht gespeichert werden.");}
           }).show());
       }catch(Exception e){notice("Druckerzertifikat konnte nicht gelesen werden. IP und LAN-Modus prüfen.");}});
    }).create();dialog.setOnShowListener(v->dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE));dialog.show();
 }
 private boolean validLocal(String id,String protocol){return id!=null&&id.matches("LP-[A-Za-z0-9-]{1,80}")&&("moonraker".equals(protocol)||"octoprint".equals(protocol)||"snapmaker".equals(protocol)||"bambu".equals(protocol));}
 private void localRead(String id,String protocol,String address){
    if(!validLocal(id,protocol)||address==null||address.length()>300||!localBusy.add(id))return;
    localExecutor.execute(()->{
      JSONObject result;
      try{String key="";JSONObject cfg=null;String stored=secrets.get("local_"+id);if(stored!=null){JSONObject candidate=new JSONObject(stored);if(protocol.equals(candidate.optString("protocol"))&&PrinterAdapters.endpoint(address).toString().equals(candidate.optString("address"))){cfg=candidate;key=cfg.optString("key","");}}
      if("bambu".equals(protocol)){if(cfg==null)throw new IOException("Bambu setup required");result=BambuLan.readStatus(address,cfg.getString("serial"),key,cfg.getString("pin"));}
      else result=PrinterAdapters.read(protocol,address,key);}
      catch(Exception e){result=new JSONObject();try{result.put("online",2);result.put("busy",-1);result.put("error","Verbindung nicht verfügbar. Adresse, WLAN und API-Schlüssel prüfen.");}catch(Exception ignored){}}
      final String payload=result.toString();
      runOnUiThread(()->{localBusy.remove(id);js("localResult("+JSONObject.quote(id)+","+JSONObject.quote(payload)+")");});
    });
 }
 private boolean checkingUpdate;
 private void checkUpdates(){
    if(checkingUpdate)return;checkingUpdate=true;notice("Updates werden gesucht.");
    new Thread(()->{
      ReleaseInfo found=null;String error=null;
      try{found=ReleaseInfo.parse(PrinterAdapters.get(new java.net.URI("https://api.github.com"),"/repos/Layerworkers/LayerMesh/releases/latest",""));}
      catch(Exception e){error=e.getMessage();}
      final ReleaseInfo release=found;final String failure=error;
      runOnUiThread(()->{
        checkingUpdate=false;
        if(release==null){new AlertDialog.Builder(this).setTitle("App-Updates").setMessage("Release-Prüfung fehlgeschlagen: "+(failure==null?"Unbekannter Fehler":failure)).setNegativeButton("Schließen",null).setPositiveButton("Releases öffnen",(d,w)->external("https://github.com/Layerworkers/LayerMesh/releases")).show();return;}
        if(ReleaseInfo.newer(release.version,"1.0.18"))new AlertDialog.Builder(this).setTitle("Update verfügbar").setMessage("Version "+release.version+" ist verfügbar. Android prüft die APK-Signatur bei der Installation.").setNegativeButton("Später",null).setPositiveButton("APK herunterladen",(d,w)->external(release.apk)).show();
        else new AlertDialog.Builder(this).setTitle("App-Updates").setMessage("Installiert: 1.0.18\nVeröffentlicht: "+release.version+"\nKein neueres Update verfügbar.").setPositiveButton("OK",null).show();
      });
    },"FarmUpdates").start();
 }
 private boolean fileBusy,printBusy,jobsBusy;
 private volatile long lastPrintAttempt;
 private void fileList(int page){
    if(cloud==null){js("filesError('Anycubic-Konto zuerst verbinden.')");return;}if(fileBusy){js("filesError('Andere Datei-Abfrage läuft.')");return;}
    fileBusy=true;CloudReader c=cloud;int g=generation;
    new Thread(()->{try{
        JSONArray rows=c.listFiles(page);runOnUiThread(()->{fileBusy=false;if(g==generation)js("filesResult("+page+","+JSONObject.quote(rows.toString())+")");});
    }catch(Exception e){runOnUiThread(()->{fileBusy=false;if(g==generation)js("filesError("+JSONObject.quote("Cloud-Dateiliste konnte nicht geladen werden.")+")");});}},"FarmFiles").start();
 }
 private void fileDetail(String id){
    if(cloud==null||!CloudPrint.id(id)){js("fileDetailError('Datei oder Verbindung fehlt.')");return;}if(fileBusy){js("fileDetailError('Andere Datei-Abfrage läuft.')");return;}
    fileBusy=true;CloudReader c=cloud;int g=generation;
    new Thread(()->{try{
        JSONObject detail=c.fileDetails(id);runOnUiThread(()->{fileBusy=false;if(g==generation)js("fileDetailResult("+JSONObject.quote(detail.toString())+")");});
    }catch(Exception e){runOnUiThread(()->{fileBusy=false;if(g==generation)js("fileDetailError("+JSONObject.quote(e instanceof IOException?e.getMessage():"Dateidetails nicht verfügbar.")+")");});}},"FarmFileDetail").start();
 }
 private void prepareStart(String printer,String file,String mapping,boolean verified){
    if(cloud==null||!CloudPrint.id(printer)||!CloudPrint.id(file)||!verified||mapping==null||mapping.length()>1024){notice("Druckdaten und Bestätigung prüfen.");return;}
    if(printBusy||(lastPrintAttempt!=0&&android.os.SystemClock.elapsedRealtime()-lastPrintAttempt<30000)){notice("Ein Druckstart wird geprüft oder wurde gerade gesendet.");return;}
    final JSONArray slots;try{slots=new JSONArray(mapping);}catch(Exception e){notice("Ungültige ACE-Auswahl.");return;}
    if(!PrintMonitor.selected(this).contains(printer)){notice("Drucker ist nicht in Layer Mesh ausgewählt.");return;}
    printBusy=true;CloudReader c=cloud;int g=generation;
    new Thread(()->{try{
      JSONObject plan=c.preparePrint(printer,file,slots);
      runOnUiThread(()->{
        if(g!=generation||!foreground){printBusy=false;return;}
        String msg=plan.optString("file")+"\nDrucker: "+plan.optString("printer")+" ("+plan.optString("model")+")\nProfil: "+plan.optString("profile","")+
          "\n"+("unknown".equals(plan.optString("compatibility"))?"Modell nicht automatisch bestätigt. Nur fortfahren, wenn du das genaue Slicer-Profil geprüft hast.":"Modellzuordnung geprüft.")+
          "\n\nDruckbett frei? Richtige Düse und Filament eingelegt? Drucker und Umgebung sicher? Der Drucker kann sich erhitzen und bewegen.";
        AlertDialog confirm=new AlertDialog.Builder(this).setTitle("Druck verbindlich starten?").setMessage(msg)
          .setNegativeButton("Abbrechen",(d,w)->printBusy=false)
          .setPositiveButton("Druck starten",(d,w)->sendConfirmed(c,g,printer,file,slots,plan)).create();
        confirm.setOnCancelListener(d->printBusy=false);confirm.show();
      });
    }catch(Exception e){runOnUiThread(()->{printBusy=false;if(g==generation)notice(e instanceof IOException?e.getMessage():"Druckprüfung fehlgeschlagen.");});}},"FarmPrintCheck").start();
 }
 private void sendConfirmed(CloudReader c,int g,String printer,String file,JSONArray slots,JSONObject plan){
    if(g!=generation||!foreground){printBusy=false;return;}
    new Thread(()->{
      boolean sent=false;String message;
      try{
        JSONObject fresh=c.preparePrint(printer,file,slots);
        if(!fresh.toString().equals(plan.toString()))throw new IOException("Druckerdaten oder Filamentauswahl wurden geändert. Bitte erneut prüfen.");
        if(g!=generation||!foreground)throw new IOException("Druckstart abgebrochen.");
        sent=true;lastPrintAttempt=android.os.SystemClock.elapsedRealtime();c.submitPrint(fresh.getJSONObject("order"));
        message="Druckauftrag an Anycubic gesendet. Der Drucker muss den Start noch bestätigen.";
      }catch(Exception e){message=sent?"Keine eindeutige Startbestätigung. Bitte zuerst den Drucker prüfen, nicht erneut starten.":e instanceof IOException?e.getMessage():"Druckstart fehlgeschlagen.";}
      final String result=message;
      runOnUiThread(()->{printBusy=false;if(g==generation){js("printSent("+JSONObject.quote(result)+")");refresh(false);pollJobs();}});
    },"FarmPrintStart").start();
 }
 private void pollJobs(){
    if(cloud==null||jobsBusy)return;jobsBusy=true;CloudReader c=cloud;int g=generation;
    new Thread(()->{try{
      JSONArray rows=c.jobs(),safe=new JSONArray();Set<String> ids=PrintMonitor.selected(this);
      if(g==generation)PrintMonitor.report(this,rows);
      for(int i=0;i<rows.length();i++){
        JSONObject j=rows.optJSONObject(i);if(j==null||!ids.contains(j.optString("printer_id","")))continue;
        JSONObject s=new JSONObject();for(String k:new String[]{"id","printer_id","gcode_name","printer_name","reason"})s.put(k,CloudPrint.text(j,k,""));
        for(String k:new String[]{"print_status","pause","progress","remain_time","print_time"}){int n=j.optInt(k,-1);if(n>=0)s.put(k,n);}
        safe.put(s);
      }
      runOnUiThread(()->{jobsBusy=false;if(g==generation)js("printJobsResult("+JSONObject.quote(safe.toString())+")");});
    }catch(Exception e){runOnUiThread(()->{jobsBusy=false;if(g==generation)js("printJobsError()");});}},"FarmJobs").start();
 }
 private void enablePrintNotifications(boolean value){
    if(!value){PrintWatchService.stop(this);PrintMonitor.setEnabled(this,false);js("notificationState(false)");return;}
    if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED){
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},88);return;
    }
    if(!PrintMonitor.permitted(this)){notice("Benachrichtigungen in den Android-App-Einstellungen erlauben.");js("notificationState(false)");return;}
    PrintMonitor.setEnabled(this,true);PrintWatchService.start(this);js("notificationState(true)");pollJobs();
 }
 @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){
    super.onRequestPermissionsResult(code,p,grants);if(code==ThermalPrinter.PERMISSION){thermal.permissionResult();return;}
    if(code==88){if(grants.length>0&&grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)enablePrintNotifications(true);else js("notificationState(false)");}
 }
 
 final java.util.concurrent.ExecutorService meshExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
 void meshRequest(String requestId,String action,String payload){
  if(requestId==null||!requestId.matches("[0-9]{1,12}")||payload==null||payload.length()>("writeInventory".equals(action)?400000:32000))return;
  meshExecutor.execute(()->{
   JSONObject result=new JSONObject();try{
    JSONObject input=new JSONObject(payload);String path="",method="GET";JSONObject data=null;
    String token=secrets.get("layermesh_session");
    switch(action){
     case "health":path="health";token=null;break;
     case "register":case "passwordLogin":case "linkCredentials":
       path=action.equals("register")?"register":action.equals("passwordLogin")?"password-login":"link-credentials";
       method="POST";data=new JSONObject();
       String username=input.getString("username").toLowerCase(java.util.Locale.ROOT);
       String password=input.getString("password");
       if(!username.matches("[a-z0-9._-]{3,32}"))throw new IOException("Benutzername prüfen.");
       if(password.length()<12||password.length()>128)throw new IOException("Passwort: 12 bis 128 Zeichen.");
       data.put("username",username).put("verifier",meshPassword(username,password));
       if(action.equals("register")){data.put("name",input.getString("name"));if(!input.optString("invite").isEmpty())data.put("invite",input.getString("invite"));}
       if(action.equals("linkCredentials"))data.put("loginKey",input.getString("loginKey"));else token=null;
       break;
     case "login":path="login";method="POST";data=input;token=null;break;
     case "join":path="join";method="POST";data=input;token=null;break;
     case "me":path="me";break;
     case "logout":path="logout";method="POST";break;
     case "farms":path="farms";break;
     case "inventory":path="my/inventory";break;
     case "printerLive":path="my/printer-live";method="POST";data=input;break;
     case "webCameraPoll":path="my/camera-relay";break;
     case "webCameraClaim":path="my/camera-relay/claim";method="POST";data=input;break;
     case "webCameraReply":path="my/camera-relay/reply";method="POST";data=input;break;
     case "printRelay":path="my/print-relay";break;
     case "writePrintRelay":path="my/print-relay";method="POST";data=input;break;
     case "writeInventory":path="my/inventory";method="PUT";data=input;break;
     case "liveScan":path="my/live-scan";break;
     case "sendScan":path="my/live-scan";method="POST";data=input;break;
     case "createFarm":path="farms";method="POST";data=input;break;
     case "invite":path="farms/"+meshId(input.getString("farm"))+"/invites";method="POST";data=new JSONObject().put("role","member");break;
     case "tutorials":path="tutorials";token=null;break;
     case "tickets":path="my/tickets";break;
     case "ticket":path="my/tickets/"+meshId(input.getString("id"));break;
     case "newTicket":path="my/tickets";method="POST";data=input;break;
     case "reply":path="my/tickets/"+meshId(input.getString("id"))+"/messages";method="POST";data=new JSONObject().put("message",input.getString("message"));break;
     case "admin":path="admin/dashboard";break;
     case "members":path="farms/"+meshId(input.getString("farm"))+"/members";break;
     case "removeMember":path="farms/"+meshId(input.getString("farm"))+"/members/"+meshId(input.getString("id"));method="DELETE";break;
     case "records":path="farms/"+meshId(input.getString("farm"))+"/records/"+meshId(input.getString("kind"));if(input.has("after")&&!input.getString("after").isEmpty())path+="?after="+meshId(input.getString("after"));break;
     case "writeRecord":case "deleteRecord":
       path="farms/"+meshId(input.getString("farm"))+"/records/"+meshId(input.getString("kind"))+"/"+meshId(input.getString("id"));
       method=action.equals("writeRecord")?"PUT":"DELETE";data=new JSONObject().put("revision",input.getInt("revision"));if(method.equals("PUT"))data.put("data",input.getJSONObject("data"));break;
     case "adminUsers":path="admin/users";break;
     case "adminTicket":path="admin/tickets/"+meshId(input.getString("id"));break;
     case "adminReply":path="admin/tickets/"+meshId(input.getString("id"))+"/messages";method="POST";data=new JSONObject().put("message",input.getString("message"));break;
     case "adminClose":path="admin/tickets/"+meshId(input.getString("id"))+"/close";method="POST";break;
     case "adminTutorial":path="admin/tutorials/"+meshId(input.getString("id"));method="PUT";data=new JSONObject().put("title",input.getString("title")).put("steps",input.getJSONArray("steps")).put("published",input.getBoolean("published"));break;
     case "rotateKey":path="rotate-key";method="POST";data=new JSONObject().put("loginKey",input.getString("loginKey"));break;
     default:throw new IOException("Unbekannte Aktion.");
    }
    if(!java.util.Arrays.asList("login","join","register","passwordLogin","tutorials","health").contains(action)&&token==null)throw new IOException("Bitte anmelden.");
    try{
     result=meshHttp(path,method,data,token);
     if(action.equals("login")||action.equals("join")||action.equals("rotateKey")||action.equals("register")||action.equals("passwordLogin")||action.equals("linkCredentials")){
      String session=result.getString("session");if(!session.matches("fms_[a-f0-9]{64}"))throw new IOException("Ungültige Sitzung.");
      secrets.put("layermesh_session",session);result.remove("session");
      if(action.equals("register")||action.equals("passwordLogin")||action.equals("linkCredentials")){String id=meshId(result.getJSONObject("user").getString("id"));secrets.put(vaultKey(id),VendorVault.derive(id,input.getString("password")));}

     }
      if(action.equals("me")){switchVendorAccount(meshId(result.getString("id")));vaultChecked=0;syncVendorVault(false,false);}
      if(action.equals("inventory"))syncVendorVault(false,false);
    }finally{if(action.equals("logout")){switchVendorAccount("");secrets.remove("layermesh_session");}}
   }catch(Exception e){if(action.equals("me"))try{if(secrets.get("layermesh_session")==null)switchVendorAccount("");}catch(Exception ignored){}result=new JSONObject();try{result.put("error",e.getMessage()==null?"Cloud-Verbindung fehlgeschlagen.":e.getMessage());}catch(Exception ignored){}}
   js("meshResult("+JSONObject.quote(requestId)+","+JSONObject.quote(result.toString())+")");
  });
 }
 static String meshPassword(String username,String password)throws Exception{
  // Unique normalized usernames are the domain-separated client KDF salt.
  byte[] salt=("layer-mesh:password:v1:"+username).getBytes(StandardCharsets.UTF_8);
  javax.crypto.spec.PBEKeySpec spec=new javax.crypto.spec.PBEKeySpec(password.toCharArray(),salt,600000,256);
  try{byte[] bytes=javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
   StringBuilder b=new StringBuilder();for(byte x:bytes)b.append(String.format(java.util.Locale.ROOT,"%02x",x&255));java.util.Arrays.fill(bytes,(byte)0);return b.toString();
  }finally{spec.clearPassword();}
 }
 String meshId(String id)throws IOException{if(!id.matches("[A-Za-z0-9_-]{1,96}"))throw new IOException("Ungültige ID.");return id;}
 JSONObject meshHttp(String path,String method,JSONObject data,String token)throws Exception{
  javax.net.ssl.HttpsURLConnection c=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://layermesh-cloud.mio-raphael.workers.dev/v1/"+path).openConnection();
  try{c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setRequestMethod(method);c.setRequestProperty("Accept","application/json");
   if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
   if(data!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(StandardCharsets.UTF_8));}}
   int status=c.getResponseCode();InputStream stream=status>=200&&status<300?c.getInputStream():c.getErrorStream();if(stream==null)throw new IOException("Cloud HTTP "+status);
   ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=stream){byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>1000000)throw new IOException("Antwort zu groß.");out.write(buf,0,n);}}
   JSONObject j=new JSONObject(out.toString("UTF-8"));if(status<200||status>=300){if(status==401&&token!=null)secrets.remove("layermesh_session");throw new IOException(j.optString("error","Cloud HTTP "+status));}return j;
  }finally{c.disconnect();}
 }

 public class Bridge{
 @JavascriptInterface public void mesh(String id,String action,String payload){meshRequest(id,action,payload);}
 @JavascriptInterface public void openAccountRecovery(){runOnUiThread(()->external("https://layermesh-cloud.mio-raphael.workers.dev/recover"));}
 @JavascriptInterface public void openMeshAdmin(){runOnUiThread(()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://layermesh-cloud.mio-raphael.workers.dev/admin")));}catch(Exception e){notice("Browser nicht verfügbar.");}});}
 @JavascriptInterface public void controlPrint(String printer,String project,String action){runOnUiThread(()->{
  if(cloud==null||printBusy||!foreground||vendorAccount.isEmpty()||!Arrays.asList("pause","resume","stop").contains(action)){notice("Druckersteuerung gerade nicht verfügbar.");return;}
  CloudReader c=cloud;int g=generation;
  String label=action.equals("pause")?"Pausieren":action.equals("resume")?"Fortsetzen":"Abbrechen";
  new AlertDialog.Builder(MainActivity.this).setTitle("Druck "+label.toLowerCase(java.util.Locale.ROOT)+"?").setMessage(action.equals("stop")?"Der laufende Druck wird endgültig abgebrochen.":"Nur ausführen, wenn die Situation am Drucker sicher ist.").setNegativeButton("Zurück",null).setPositiveButton(label,(d,w)->{
   if(printBusy||g!=generation||!foreground)return;printBusy=true;
   new Thread(()->{try{c.controlPrint(printer,project,action);runOnUiThread(()->{printBusy=false;if(g==generation){notice("Befehl gesendet. Druckerstatus prüfen.");refresh(false);pollJobs();}});}catch(Exception e){runOnUiThread(()->{printBusy=false;if(g==generation)notice(e instanceof IOException?e.getMessage():"Druckerbefehl nicht bestätigt.");});}},"FarmControl").start();
  }).show();
 });}
 @JavascriptInterface public void printerSetting(String printer,String project,String kind){runOnUiThread(()->{
  if(cloud==null||printBusy||!foreground||vendorAccount.isEmpty()||!Arrays.asList("fan","speed","light").contains(kind)){notice("Einstellung gerade nicht verfügbar.");return;}
  CloudReader c=cloud;int g=generation;printBusy=true;
  new Thread(()->{try{
   JSONArray options=c.settingChoices(printer,project,kind);
   String[] names=new String[options.length()];int[] values=new int[options.length()];
   for(int i=0;i<options.length();i++){names[i]=options.getJSONObject(i).getString("label");values[i]=options.getJSONObject(i).getInt("value");}
   runOnUiThread(()->{printBusy=false;if(g!=generation||!foreground)return;
    String title=kind.equals("fan")?"Bauteillüfter":kind.equals("speed")?"Druckgeschwindigkeit":"Beleuchtung";
    new AlertDialog.Builder(MainActivity.this).setTitle(title+" (Beta)").setItems(names,(d,i)->{
     if(g!=generation||printBusy||!foreground)return;
     new AlertDialog.Builder(MainActivity.this).setTitle(names[i]+" anwenden?").setMessage("Der Befehl wird an den ausgewählten Drucker gesendet. Drucker und Material vor der Änderung prüfen.").setNegativeButton("Zurück",null).setPositiveButton("Anwenden",(dd,w)->{
      if(g!=generation||printBusy||!foreground)return;printBusy=true;
      new Thread(()->{try{c.applySetting(printer,project,kind,values[i]);runOnUiThread(()->{printBusy=false;if(g==generation){notice("Befehl gesendet. Tatsächlichen Druckerstatus prüfen.");refresh(false);pollJobs();}});}catch(Exception e){runOnUiThread(()->{printBusy=false;if(g==generation)notice(e instanceof IOException?e.getMessage():"Einstellung nicht bestätigt.");});}},"FarmSetting").start();
     }).show();
    }).setNegativeButton("Schließen",null).show();
   });
  }catch(Exception e){runOnUiThread(()->{printBusy=false;if(g==generation)notice(e instanceof IOException?e.getMessage():"Einstellungen nicht verfügbar.");});}},"FarmSettingCheck").start();
 });}
 @JavascriptInterface public void openModelCatalog(String source){runOnUiThread(()->external("makerworld".equals(source)?"https://makerworld.com/de":"https://www.makeronline.com/en"));}
 @JavascriptInterface public void listCloudFiles(int page){runOnUiThread(()->fileList(page));}
 @JavascriptInterface public void cloudFileDetail(String id){runOnUiThread(()->fileDetail(id));}
 @JavascriptInterface public void prepareCloudPrint(String printer,String file,String mapping,boolean verified){runOnUiThread(()->prepareStart(printer,file,mapping,verified));}
 @JavascriptInterface public void refreshPrintJobs(){runOnUiThread(MainActivity.this::pollJobs);}
 @JavascriptInterface public boolean notificationsEnabled(){return PrintMonitor.enabled(MainActivity.this)&&PrintMonitor.permitted(MainActivity.this);}
 @JavascriptInterface public void setPrintNotifications(boolean value){runOnUiThread(()->enablePrintNotifications(value));}

 @JavascriptInterface public void checkUpdates(){runOnUiThread(MainActivity.this::checkUpdates);}

 @JavascriptInterface public void ready(){runOnUiThread(()->{if(pageReady)return;pageReady=true;enableNfc(false);});}
 @JavascriptInterface public String getInventoryOwner(){return getSharedPreferences("farm_data",MODE_PRIVATE).getString("inventory_owner","");}
 @JavascriptInterface public boolean setInventoryOwner(String owner){if(owner==null||!owner.matches("[A-Za-z0-9_-]{1,96}"))return false;SharedPreferences p=getSharedPreferences("farm_data",MODE_PRIVATE);String old=p.getString("inventory_owner","");return (old.isEmpty()||old.equals(owner))&&p.edit().putString("inventory_owner",owner).commit();}
 @JavascriptInterface public String getLocalData(){try{return getSharedPreferences("farm_data",MODE_PRIVATE).getString("state","");}catch(Exception e){return "";}}
 @JavascriptInterface public boolean saveLocalData(String data){return persistState(data);}
 @JavascriptInterface public boolean preserveRecovery(String data){return preserveState(data);}
 @JavascriptInterface public String getRecovery(){return getSharedPreferences("farm_data",MODE_PRIVATE).getString("recovery_state","");}
 @JavascriptInterface public String getPreviousData(){return getSharedPreferences("farm_data",MODE_PRIVATE).getString("previous_state","");}
 @JavascriptInterface public String getPendingBackup(){return getSharedPreferences("farm_data",MODE_PRIVATE).getString("pending_import","");}
 @JavascriptInterface public void clearPendingBackup(){getSharedPreferences("farm_data",MODE_PRIVATE).edit().remove("pending_import").commit();}
 @JavascriptInterface public void chooseBackup(){runOnUiThread(()->{try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),BACKUP_PICK);}catch(Exception e){notice("Dateiauswahl fehlgeschlagen.");}});}
 @JavascriptInterface public void configureLocal(String id,String protocol,String address){runOnUiThread(()->MainActivity.this.configureLocal(id,protocol,address));}
 @JavascriptInterface public void pollLocal(String id,String protocol,String address){runOnUiThread(()->localRead(id,protocol,address));}
 @JavascriptInterface public void removeLocal(String id){if(id!=null&&id.matches("LP-[A-Za-z0-9-]{1,80}"))secrets.remove("local_"+id);}
 @JavascriptInterface public void openUpdates(){runOnUiThread(()->external("https://github.com/Layerworkers/LayerMesh/releases"));}
 @JavascriptInterface public void openBuilds(){runOnUiThread(()->external("https://github.com/Layerworkers/LayerMesh/actions"));}

 @JavascriptInterface public void loginCloud(){runOnUiThread(MainActivity.this::loginCloud);}
 private boolean webCameraBusy=false;
 private String sealWebCamera(JSONObject session,String key)throws Exception{
  JSONObject allowed=new JSONObject();for(String k:new String[]{"appid","channel","rtc_token","client_uid","publisher_uid","encryption_mode","encryption_key","encryption_kdf_salt"})if(session.has(k))allowed.put(k,session.get(k));
  byte[] raw=allowed.toString().getBytes(StandardCharsets.UTF_8);if(raw.length>16000)throw new IOException("Kameradaten zu groß.");
  byte[] publicBytes=java.util.Base64.getDecoder().decode(key);
  java.security.PublicKey pub=java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.X509EncodedKeySpec(publicBytes));
  if(!(pub instanceof java.security.interfaces.RSAPublicKey)||((java.security.interfaces.RSAPublicKey)pub).getModulus().bitLength()!=2048)throw new IOException("Ungültiger Kameraschlüssel.");
  byte[] aes=new byte[32],iv=new byte[12];java.security.SecureRandom rng=new java.security.SecureRandom();rng.nextBytes(aes);rng.nextBytes(iv);
  javax.crypto.Cipher wrap=javax.crypto.Cipher.getInstance("RSA/ECB/OAEPPadding");
  wrap.init(javax.crypto.Cipher.ENCRYPT_MODE,pub,new javax.crypto.spec.OAEPParameterSpec("SHA-256","MGF1",java.security.spec.MGF1ParameterSpec.SHA256,javax.crypto.spec.PSource.PSpecified.DEFAULT));
  javax.crypto.Cipher cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,new javax.crypto.spec.SecretKeySpec(aes,"AES"),new javax.crypto.spec.GCMParameterSpec(128,iv));
  java.util.Base64.Encoder enc=java.util.Base64.getEncoder();String result="v1."+enc.encodeToString(wrap.doFinal(aes))+"."+enc.encodeToString(iv)+"."+enc.encodeToString(cipher.doFinal(raw));Arrays.fill(aes,(byte)0);Arrays.fill(raw,(byte)0);return result;
 }
 @JavascriptInterface public void approveWebCamera(String request,String printer,String key){runOnUiThread(()->{
  if(request==null||!request.matches("[A-Za-z0-9_-]{1,96}")||printer==null||!printer.matches("[1-9][0-9]{0,18}")||key==null||!key.matches("[A-Za-z0-9+/]{392}")||cloud==null||!foreground||vendorAccount.isEmpty()||webCameraBusy)return;
  String owner=vendorAccount;int g=generation;CloudReader reader=cloud;webCameraBusy=true;
  Runnable deny=()->{webCameraBusy=false;if(owner.equals(vendorAccount))js("webCameraReply("+JSONObject.quote(owner)+","+JSONObject.quote(request)+",null)");};
  new AlertDialog.Builder(MainActivity.this).setTitle("Live-Kamera im Browser freigeben?").setMessage("Ein Browser mit deinem Layer-Mesh-Konto möchte das Kamerabild ansehen. Nur bestätigen, wenn du diese Anfrage gerade selbst gestellt hast.").setNegativeButton("Ablehnen",(d,w)->deny.run()).setOnCancelListener(d->deny.run()).setPositiveButton("Freigeben",(d,w)->{
   if(g!=generation||!foreground||!owner.equals(vendorAccount)){deny.run();return;}
   new Thread(()->{try{String sealed=sealWebCamera(reader.openCamera(printer),key);runOnUiThread(()->{webCameraBusy=false;if(g==generation&&owner.equals(vendorAccount))js("webCameraReply("+JSONObject.quote(owner)+","+JSONObject.quote(request)+","+JSONObject.quote(sealed)+")");});}
   catch(Exception e){runOnUiThread(()->{deny.run();notice("Browser-Kamera konnte nicht geöffnet werden.");});}},"WebCamera").start();
  }).show();
 });}
 @JavascriptInterface public void cloudCamera(String id){runOnUiThread(()->MainActivity.this.cloudCamera(id));}
 @JavascriptInterface public void closeCloudCamera(){runOnUiThread(()->{if(cameraViewer!=null)cameraViewer.dismiss();});}
 @JavascriptInterface public void positionCamera(String id,double x,double y,double w,double h,double scale,boolean show){runOnUiThread(()->{
  if(cameraViewer==null||!cameraId.equals(id)||!Double.isFinite(scale)||scale<0.5||scale>8)return;
  if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(w)||!Double.isFinite(h)||w<0||h<0||w>3000||h>3000||Math.abs(x)>10000||Math.abs(y)>10000)return;
  cameraViewer.position((int)Math.round(x*scale),(int)Math.round(y*scale),(int)Math.round(w*scale),(int)Math.round(h*scale),show);
 });}
 @JavascriptInterface public void configureCloud(){runOnUiThread(MainActivity.this::configure);}
 @JavascriptInterface public void refreshCloud(){runOnUiThread(()->refresh(false));}
 @JavascriptInterface public void disconnectCloud(){runOnUiThread(()->{PrintWatchService.stop(MainActivity.this);generation++;busy=false;cloud=null;String id=vendorAccount;secrets.remove("anycubic");secrets.remove(vaultRecordKey(id));meshExecutor.execute(()->{if(id.equals(vendorAccount))syncVendorVault(false,true);});PrintMonitor.reset(MainActivity.this);cloudTimer.removeCallbacks(poll);if(cameraViewer!=null)cameraViewer.dismiss();android.webkit.CookieManager.getInstance().removeAllCookies(null);android.webkit.WebStorage.getInstance().deleteOrigin("https://cloud-universe.anycubic.com");android.webkit.WebStorage.getInstance().deleteOrigin("https://uc.makeronline.com");js("cloudDisconnected()");});}
 @JavascriptInterface public void openOfficialApp(){runOnUiThread(MainActivity.this::official);}
 @JavascriptInterface public void openCloud(){runOnUiThread(()->external("https://cloud-universe.anycubic.com/"));}
 @JavascriptInterface public void openCamera(String url){runOnUiThread(()->{try{Uri u=Uri.parse(url);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null)throw new IllegalArgumentException();new AlertDialog.Builder(MainActivity.this).setTitle("Kameralink öffnen").setMessage(u.getHost()+" – externe App").setNegativeButton("Abbrechen",null).setPositiveButton("Öffnen",(d,w)->external(url)).show();}catch(Exception e){notice("Gültige HTTPS-Adresse erforderlich.");}});}
 @JavascriptInterface public void readNfc(){runOnUiThread(()->arm(null));}
 @JavascriptInterface public void writeNfc(String id){if(id==null||!id.matches("FM-[0-9]+"))return;runOnUiThread(()->new AlertDialog.Builder(MainActivity.this).setTitle("NFC beschreiben").setMessage("Nur eigenen Tag verwenden. Vorhandene Daten werden überschrieben. "+id).setNegativeButton("Abbrechen",null).setPositiveButton("Weiter",(d,w)->arm(id)).show());}
 @JavascriptInterface public void stopNfc(){runOnUiThread(()->{writeId=null;enableNfc(false);});}
 @JavascriptInterface public void scanQr(){runOnUiThread(()->{try{if(cameraViewer!=null)cameraViewer.dismiss();startActivityForResult(new Intent(MainActivity.this,ScannerActivity.class),SCAN);}catch(Exception e){notice("Kamera konnte nicht geöffnet werden.");}});}
 @JavascriptInterface public void printLabels(String h){if(h==null||h.length()>5000000)return;runOnUiThread(()->{try{printWeb=new WebView(MainActivity.this);printWeb.getSettings().setJavaScriptEnabled(false);printWeb.getSettings().setBlockNetworkLoads(true);printWeb.getSettings().setAllowFileAccess(false);printWeb.getSettings().setAllowContentAccess(false);printWeb.setWebViewClient(new WebViewClient(){boolean done;@Override public void onPageFinished(WebView v,String u){if(done)return;done=true;PrintManager p=(PrintManager)getSystemService(PRINT_SERVICE);p.print("Layer Mesh Etiketten",v.createPrintDocumentAdapter("Layer Mesh Etiketten"),null);}});printWeb.loadDataWithBaseURL(null,h,"text/html","UTF-8",null);}catch(Exception e){notice("Druckdienst nicht verfügbar.");}});}
 @JavascriptInterface public String thermalSelected(){return thermal.selected();}
 @JavascriptInterface public void thermalChoose(){runOnUiThread(()->thermal.choose());}
 @JavascriptInterface public void thermalForget(){runOnUiThread(()->thermal.forget());}
 @JavascriptInterface public void thermalTest(){runOnUiThread(()->thermal.test());}
 @JavascriptInterface public void thermalPrint(String base64){runOnUiThread(()->thermal.print(base64));}
 @JavascriptInterface public void savePng(String name,String base64){
    if(name==null||!name.matches("[a-zA-Z0-9_.-]{1,100}\\.png")||base64==null||base64.length()>4000000)return;
    try{byte[] bytes=android.util.Base64.decode(base64,android.util.Base64.NO_WRAP);if(bytes.length<8||bytes[0]!=(byte)137||bytes[1]!=80||bytes[2]!=78||bytes[3]!=71)return;
     runOnUiThread(()->{pendingExport=bytes;try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/png").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);}catch(Exception e){pendingExport=null;notice("Datei-Dialog nicht verfügbar.");}});
    }catch(Exception e){notice("PNG konnte nicht gespeichert werden.");}
 }
 @JavascriptInterface public void saveFile(String name,String value,String type){if(name==null||value==null||value.length()>5000000||!name.matches("[a-zA-Z0-9_.-]{1,100}"))return;runOnUiThread(()->{pendingExport=value.getBytes(StandardCharsets.UTF_8);try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/svg+xml".equals(type)?type:"application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),SAVE);}catch(Exception e){pendingExport=null;notice("Datei-Dialog nicht verfügbar.");}});}
 }
}