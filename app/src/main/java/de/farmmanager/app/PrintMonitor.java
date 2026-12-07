package de.farmmanager.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.work.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class PrintMonitor extends Worker {
    private static final String WORK="farmmanager-print-monitor";
    public PrintMonitor(Context context,WorkerParameters params){super(context,params);}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("print_monitor",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return prefs(c).getBoolean("enabled",false);}
    static boolean permitted(Context c){
        return (Build.VERSION.SDK_INT<33||c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED)
            &&c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    static synchronized void reset(Context c){prefs(c).edit().remove("seen").remove("last").remove("baseline").commit();}
    static void setEnabled(Context c,boolean value){
        boolean old=enabled(c);if(value&&!old)reset(c);
        prefs(c).edit().putBoolean("enabled",value).apply();
        WorkManager w=WorkManager.getInstance(c);
        if(value){Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
            w.enqueueUniquePeriodicWork(WORK,ExistingPeriodicWorkPolicy.KEEP,new PeriodicWorkRequest.Builder(PrintMonitor.class,15,TimeUnit.MINUTES).setConstraints(constraints).build());
        }else w.cancelUniqueWork(WORK);
    }
    static String terminal(JSONObject j){
        int status=j.optInt("print_status",-1);
        if(status==2)return "finished";
        if(status==3){String reason=j.optString("reason","").trim();return reason.isEmpty()||reason.equals("0")||reason.equalsIgnoreCase("null")?"cancelled":"failed";}
        return "";
    }
    static Set<String> selected(Context c){
        Set<String> ids=new HashSet<>();
        try{JSONObject d=new JSONObject(c.getSharedPreferences("farm_data",Context.MODE_PRIVATE).getString("state","{}"));JSONArray a=d.optJSONArray("printers");
            if(a!=null)for(int i=0;i<a.length();i++){JSONObject p=a.optJSONObject(i);if(p!=null&&CloudPrint.id(p.optString("cloudId","")))ids.add(p.optString("cloudId"));}
        }catch(Exception ignored){}return ids;
    }
    static synchronized void report(Context c,JSONArray jobs)throws Exception{
        if(!enabled(c)||!permitted(c))return;
        Set<String> ids=selected(c);if(ids.isEmpty())return;
        SharedPreferences p=prefs(c);JSONObject seen=new JSONObject(p.getString("seen","{}")),next=new JSONObject();
        boolean baseline=p.getBoolean("baseline",false);
        for(int i=0;i<jobs.length();i++){
            JSONObject j=jobs.optJSONObject(i);if(j==null||!ids.contains(j.optString("printer_id","")))continue;
            String id=j.optString("id","");if(!CloudPrint.id(id))continue;
            String end=terminal(j),old=seen.optString(id,"");
            if(end.isEmpty()){next.put(id,old.isEmpty()?"active":old);continue;}
            if(baseline&&!end.equals(old)&&("active".equals(old)||(old.isEmpty()&&recent(j,p.getLong("last",0)))))show(c,j,end,id);
            next.put(id,end);
        }
        int count=next.length();Iterator<String> it=seen.keys();while(it.hasNext()&&count<500){String id=it.next();if(!next.has(id)){next.put(id,seen.get(id));count++;}}
        p.edit().putString("seen",next.toString()).putBoolean("baseline",true).putLong("last",System.currentTimeMillis()/1000).commit();
    }
    static boolean recent(JSONObject j,long last){long end=j.optLong("end_time",0);return last>0&&end>=last-120&&end<=System.currentTimeMillis()/1000+120;}
    static void show(Context c,JSONObject j,String result,String id){
        if(!permitted(c))return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("print_results","Druckstatus",NotificationManager.IMPORTANCE_DEFAULT));
        String title="finished".equals(result)?"Druck fertig":"failed".equals(result)?"Druck fehlgeschlagen":"Druck abgebrochen";
        String body=CloudPrint.text(j,"printer_name","Drucker")+" · "+CloudPrint.text(j,"gcode_name","Druckauftrag");
        if("failed".equals(result))body+="\n"+CloudPrint.text(j,"reason","Fehler");
        PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(c,"print_results").setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle(title).setContentText(body).setStyle(new Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build();
        nm.notify("job-"+id,1,n);
    }
    @Override public Result doWork(){
        Context c=getApplicationContext();if(!enabled(c)||!permitted(c))return Result.success();
        try{SecureStore store=new SecureStore(c);String before=store.get("anycubic");if(before==null)return Result.success();
            CloudReader reader=CloudReader.savedSession(store);if(reader==null)return Result.success();
            JSONArray rows=reader.jobs();if(before.equals(store.get("anycubic")))report(c,rows);return Result.success();
        }catch(Exception e){return Result.retry();}
    }
}