package de.farmmanager.app;

import android.app.*;
import android.content.*;
import android.os.IBinder;
import org.json.JSONArray;
import java.util.concurrent.*;

// User-enabled, visible background print monitoring; periodic WorkManager remains a fallback.
public final class PrintWatchService extends Service {
    private static final String CHANNEL="print_watch";
    private static final int NOTICE=8001;
    private ScheduledExecutorService executor;
    static volatile boolean appVisible;
    static void start(Context c){
        if(!PrintMonitor.enabled(c)||!PrintMonitor.permitted(c))return;
        try{if(new SecureStore(c).get("anycubic")!=null)c.startForegroundService(new Intent(c,PrintWatchService.class));}
        catch(Exception ignored){} // Android may restrict foreground service starts; keep WorkManager fallback.
    }
    static void stop(Context c){c.stopService(new Intent(c,PrintWatchService.class));}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"stop".equals(intent.getAction())){PrintMonitor.setEnabled(this,false);stopSelf();return START_NOT_STICKY;}
        if(!PrintMonitor.enabled(this)||!PrintMonitor.permitted(this)){stopSelf();return START_NOT_STICKY;}
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Drucküberwachung im Hintergrund",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,PrintWatchService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Layer Mesh · Drucküberwachung").setContentText("Prüft laufende Drucke auch im Hintergrund.")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null,"Beenden",stop).build()).build();
        startForeground(NOTICE,n);
        if(executor==null){executor=Executors.newSingleThreadScheduledExecutor();executor.scheduleWithFixedDelay(this::check,0,45,TimeUnit.SECONDS);}
        return START_NOT_STICKY;
    }
    private void check(){
        if(!PrintMonitor.enabled(this)||!PrintMonitor.permitted(this)){stopSelf();return;}
        if(appVisible)return; // MainActivity polls while visible.
        try{
            SecureStore store=new SecureStore(this);String before=store.get("anycubic");
            if(before==null){stopSelf();return;}
            CloudReader reader=CloudReader.savedSession(store);if(reader==null)return;
            JSONArray rows=reader.jobs();
            if(!Thread.currentThread().isInterrupted()&&before.equals(store.get("anycubic"))&&PrintMonitor.enabled(this))PrintMonitor.report(this,rows);
        }catch(Exception ignored){} // A network failure is not a finished or failed print.
    }
    @Override public void onDestroy(){if(executor!=null){executor.shutdownNow();executor=null;}stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
