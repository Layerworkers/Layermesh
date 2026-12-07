package de.farmmanager.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Local-only peripheral settings, deliberately separate from farm data and accounts. */
@SuppressLint("MissingPermission")
final class ThermalPrinter {
 static final int PERMISSION=91;
 private static UUID uuid(String s){return UUID.fromString("0000"+s+"-0000-1000-8000-00805f9b34fb");}
 private static final UUID SERVICE=uuid("ae30"), WRITE=uuid("ae01"), NOTIFY=uuid("ae02"), CCC=uuid("2902");
 private final MainActivity host;
 private final SharedPreferences prefs;
 private final Handler ui=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile boolean busy,closed;
 private BluetoothLeScanner scanner;private ScanCallback scan;
 private final Map<String,String> found=new LinkedHashMap<>();
 private volatile Session active;
 private Runnable afterPermission;
 ThermalPrinter(MainActivity host){this.host=host;prefs=host.getSharedPreferences("thermal_printer",Context.MODE_PRIVATE);}
 String selected(){return prefs.getString("name","");}
 private BluetoothAdapter adapter(){BluetoothManager m=host.getSystemService(BluetoothManager.class);return m==null?null:m.getAdapter();}
 private void message(String m){ui.post(()->{if(!closed)host.notice(m);});}
 private void state(){host.js("thermalState("+org.json.JSONObject.quote(selected())+")");}
 private boolean permitted(){if(Build.VERSION.SDK_INT>=31)return host.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&host.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;return host.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
 private void permission(Runnable r){
  if(closed)return;if(permitted()){r.run();return;}
  afterPermission=r;host.requestPermissions(Build.VERSION.SDK_INT>=31?new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION},PERMISSION);
 }
 void permissionResult(){Runnable r=afterPermission;afterPermission=null;if(permitted()&&r!=null)r.run();else message("Bluetooth-Berechtigung fehlt.");}
 private BluetoothAdapter enabled()throws IOException{BluetoothAdapter a=adapter();if(a==null||!a.isEnabled())throw new IOException("Bluetooth einschalten.");return a;}
 void choose(){permission(this::startScan);}
 private void startScan(){
  if(busy||scan!=null){message("Bluetooth-Vorgang läuft bereits.");return;}
  try{
   scanner=enabled().getBluetoothLeScanner();if(scanner==null)throw new IOException("Bluetooth-Suche nicht verfügbar.");
   found.clear();
   AlertDialog wait=new AlertDialog.Builder(host).setTitle("Etikettendrucker suchen").setMessage("Drucker einschalten und die bisherige Druck-App schließen. Suche nach kompatiblen Bluetooth-Geräten …").setNegativeButton("Abbrechen",(d,w)->stopScan()).create();
   scan=new ScanCallback(){
    @Override public void onScanResult(int type,ScanResult r){ui.post(()->{
     if(scan!=this||found.size()>=30||r==null)return;
     try{
      String name=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();
      if(name==null)name=r.getDevice().getName();
      List<ParcelUuid> ids=r.getScanRecord()==null?null:r.getScanRecord().getServiceUuids();
      boolean service=ids!=null&&ids.contains(new ParcelUuid(SERVICE));
      boolean known=name!=null&&name.toUpperCase(Locale.ROOT).matches("(GB0[1-5]|GT0[12489]|MX0[5689]|MX1[0123]|YT0[12]|MXTP|PD01)([-_ ].*)?");
      if(service||known)found.put(r.getDevice().getAddress(),name==null?"Unbekannter Cat-Printer":name);
     }catch(Exception ignored){}
    });}
    @Override public void onScanFailed(int code){ui.post(()->{if(scan!=this)return;stopScan();wait.dismiss();message("Bluetooth-Suche fehlgeschlagen: "+code);});}
   };
   ScanCallback current=scan;wait.setOnCancelListener(d->stopScan());wait.show();
   scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scan);
   ui.postDelayed(()->{if(scan!=current||closed)return;stopScan();wait.dismiss();showDevices();},8000);
  }catch(Exception e){stopScan();message(e.getMessage()==null?"Bluetooth-Suche fehlgeschlagen.":e.getMessage());}
 }
 private void stopScan(){ScanCallback old=scan;scan=null;if(scanner!=null&&old!=null)try{scanner.stopScan(old);}catch(Exception ignored){}scanner=null;}
 private void showDevices(){
  if(closed)return;
  if(found.isEmpty()){new AlertDialog.Builder(host).setTitle("Kein kompatibles Gerät gefunden").setMessage("Drucker einschalten, andere Druck-App schließen und erneut suchen. Falls er nicht erscheint, bitte den Bluetooth-Namen aus der Hersteller-App prüfen.").setPositiveButton("OK",null).show();return;}
  List<String> addresses=new ArrayList<>(found.keySet());String[] labels=new String[addresses.size()];
  for(int i=0;i<labels.length;i++)labels[i]=found.get(addresses.get(i))+" · "+addresses.get(i);
  new AlertDialog.Builder(host).setTitle("Deinen Drucker auswählen").setItems(labels,(d,i)->verify(addresses.get(i),found.get(addresses.get(i)))).setNegativeButton("Abbrechen",null).show();
 }
 private void verify(String address,String name){
  run(address,null,()->{if(!prefs.edit().putString("address",address).putString("name",name).commit())throw new IOException("Drucker konnte nicht gespeichert werden.");}, "Drucker gespeichert. Jetzt Testdruck oder Etikett drucken.");
 }
 void forget(){if(busy){message("Druckvorgang läuft.");return;}prefs.edit().clear().commit();state();}
 void test(){
  permission(()->{
   Bitmap b=Bitmap.createBitmap(384,100,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(Color.WHITE);
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(Color.BLACK);p.setTextSize(25);c.drawText("Layer Mesh",20,34,p);p.setTextSize(18);c.drawText("Bluetooth-Test",20,65,p);c.drawRect(20,80,364,82,p);
   try{printBitmap(b);}finally{b.recycle();}
  });
 }
 void print(String data){
  permission(()->{
   if(data==null||data.length()>1800000){message("Etikett zu groß.");return;}
   try{
    byte[] raw=android.util.Base64.decode(data,android.util.Base64.NO_WRAP);
    BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,o);
    if(o.outWidth<1||o.outWidth>900||o.outHeight<1||o.outHeight>900)throw new IOException("Ungültige Etikettengröße.");
    Bitmap b=BitmapFactory.decodeByteArray(raw,0,raw.length);if(b==null)throw new IOException("Etikett nicht lesbar.");
    try{printBitmap(b);}finally{b.recycle();}
   }catch(Exception e){message("Etikett nicht druckbar: "+e.getMessage());}
  });
 }
 private void printBitmap(Bitmap b){
  if(busy){message("Druckvorgang läuft bereits.");return;}
  String address=prefs.getString("address","");
  if(!BluetoothAdapter.checkBluetoothAddress(address)){message("Zuerst Bluetooth-Drucker auswählen.");return;}
  int width=Math.min(384,b.getWidth()),height=Math.max(1,(int)Math.round(b.getHeight()*(double)width/b.getWidth()));
  if(height>ThermalProtocol.MAX_ROWS){message("Etikett zu lang.");return;}
  Bitmap padded=Bitmap.createBitmap(384,height,Bitmap.Config.ARGB_8888);
  try{
   Canvas c=new Canvas(padded);c.drawColor(Color.WHITE);
   c.drawBitmap(b,null,new Rect((384-width)/2,0,(384-width)/2+width,height),null);
   byte[][] rows=new byte[height][];int[] pixels=new int[384];for(int y=0;y<height;y++){padded.getPixels(pixels,0,384,0,y,384,1);rows[y]=ThermalProtocol.row(pixels);}
   run(address,ThermalProtocol.job(rows),null,"Druckdaten gesendet. Bitte Ausdruck am Gerät prüfen.");
  }finally{padded.recycle();}
 }
 interface Checked{void run()throws Exception;}
 private void run(String address,byte[] job,Checked success,String done){
  if(closed||busy){message("Bluetooth-Vorgang läuft bereits.");return;}
  busy=true;message(job==null?"Drucker wird geprüft …":"Etikett wird gesendet …");
  worker.execute(()->{
   Session session=new Session();active=session;
   try{
    BluetoothDevice device=enabled().getRemoteDevice(address);
    session.connect(device);
    if(job!=null)session.send(job);
    if(success!=null)success.run();
    message(done);
   }catch(Exception e){message("Bluetooth-Drucker: "+(e.getMessage()==null?"Verbindung fehlgeschlagen.":e.getMessage()));}
   finally{session.close();active=null;busy=false;ui.post(()->{if(!closed)state();});}
  });
 }
 void close(){closed=true;stopScan();worker.shutdownNow();Session s=active;if(s!=null)s.close();}
 private final class Session extends BluetoothGattCallback {
  volatile BluetoothGatt gatt;volatile BluetoothGattCharacteristic tx;volatile boolean disconnected,paused;volatile int fault;
  final CountDownLatch ready=new CountDownLatch(1);
  final BlockingQueue<Integer> writes=new LinkedBlockingQueue<>();
  volatile String error;
  void connect(BluetoothDevice d)throws Exception{
   gatt=d.connectGatt(host,false,this,BluetoothDevice.TRANSPORT_LE);
   if(gatt==null||!ready.await(15,TimeUnit.SECONDS))throw new IOException("Verbindungszeit überschritten.");
   if(error!=null||disconnected||tx==null)throw new IOException(error==null?"Druckdienst nicht unterstützt.":error);
  }
  void fail(String m){error=m;ready.countDown();}
  @Override public void onConnectionStateChange(BluetoothGatt g,int status,int newState){
   if(status!=BluetoothGatt.GATT_SUCCESS||newState==BluetoothProfile.STATE_DISCONNECTED){disconnected=true;fail("Verbindung unterbrochen ("+status+").");writes.offer(-1);return;}
   if(newState==BluetoothProfile.STATE_CONNECTED&&!g.discoverServices())fail("Druckdienste konnten nicht gelesen werden.");
  }
  @Override public void onServicesDiscovered(BluetoothGatt g,int status){
   if(status!=BluetoothGatt.GATT_SUCCESS){fail("Druckdienst nicht erreichbar.");return;}
   BluetoothGattService svc=g.getService(SERVICE);if(svc==null){fail("Kein unterstützter AE30-Druckdienst.");return;}
   BluetoothGattCharacteristic w=svc.getCharacteristic(WRITE),n=svc.getCharacteristic(NOTIFY);
   if(w==null||n==null||(w.getProperties()&(BluetoothGattCharacteristic.PROPERTY_WRITE|BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE))==0){fail("Nicht unterstütztes Druckprotokoll.");return;}
   BluetoothGattDescriptor desc=n.getDescriptor(CCC);
   if(desc==null||!g.setCharacteristicNotification(n,true)){fail("Statuskanal nicht verfügbar.");return;}
   tx=w;
   if(Build.VERSION.SDK_INT>=33){if(g.writeDescriptor(desc,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)!=BluetoothStatusCodes.SUCCESS)fail("Statuskanal konnte nicht aktiviert werden.");}
   else{desc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!g.writeDescriptor(desc))fail("Statuskanal konnte nicht aktiviert werden.");}
  }
  @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){if(status!=BluetoothGatt.GATT_SUCCESS)fail("Statuskanal konnte nicht aktiviert werden.");else ready.countDown();}
  @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){if(WRITE.equals(c.getUuid()))writes.offer(status);}
  @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(Build.VERSION.SDK_INT<33)notification(c.getValue());}
  @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){notification(value);}
  private void notification(byte[] v){
   if(v==null||v.length<9||(v[0]&255)!=0x51||(v[1]&255)!=0x78)return;
   if((v[2]&255)==0xAE&&v[4]==1){if(v[6]==0x10)paused=true;else if(v[6]==0)paused=false;}
   if((v[2]&255)==0xA3&&v[4]>=1)fault=v[6]&7; // paper, lid, thermal error
  }
  void send(byte[] job)throws Exception{
   int type=(tx.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE)!=0?BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT:BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
   // Default ATT MTU: safe 20-byte chunks, bounded pacing; stop on device flow control.
   for(int offset=0;offset<job.length;offset+=20){
    long deadline=SystemClock.elapsedRealtime()+15000;
    while(paused&&!disconnected&&fault==0&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(50);
    if(disconnected||closed||fault!=0||paused)throw new IOException("Drucker meldet Fehler oder Pause. Papier, Deckel und Temperatur prüfen.");
    byte[] chunk=Arrays.copyOfRange(job,offset,Math.min(job.length,offset+20));writes.clear();
    boolean sent;
    if(Build.VERSION.SDK_INT>=33)sent=gatt.writeCharacteristic(tx,chunk,type)==BluetoothStatusCodes.SUCCESS;
    else{tx.setWriteType(type);tx.setValue(chunk);sent=gatt.writeCharacteristic(tx);}
    if(!sent)throw new IOException("Bluetooth-Schreibvorgang abgelehnt.");
    Integer status=writes.poll(5,TimeUnit.SECONDS);if(status==null||status!=BluetoothGatt.GATT_SUCCESS)throw new IOException("Bluetooth-Übertragung nicht bestätigt.");
    Thread.sleep(25);
   }
   Thread.sleep(500);if(disconnected||fault!=0)throw new IOException("Druckerstatus prüfen.");
  }
  void close(){BluetoothGatt g=gatt;gatt=null;if(g!=null){try{g.disconnect();}catch(Exception ignored){}try{g.close();}catch(Exception ignored){}}}
 }
}
