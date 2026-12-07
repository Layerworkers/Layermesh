package de.farmmanager.app;
import java.io.*;
import java.net.*;
import org.json.*;

final class PrinterAdapters {
    // All supported connectors are read-only. Plain HTTP is restricted to RFC1918 IPv4 addresses.
    static URI endpoint(String value) throws Exception {
        URI u = new URI(value.trim());
        String host = u.getHost(), scheme = u.getScheme();
        if (host == null || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null ||
            !(u.getPath().isEmpty() || u.getPath().equals("/")) ||
            (!"https".equals(scheme) && !"http".equals(scheme)))
            throw new IOException("Bitte Basisadresse ohne Pfad eingeben.");
        if ("http".equals(scheme) && !privateIpv4(host))
            throw new IOException("HTTP ist nur für private IPv4-Adressen erlaubt.");
        return new URI(scheme, null, host, u.getPort(), null, null, null);
    }
    static boolean privateIpv4(String host) {
        if (host == null || !host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] p = host.split("\\."); int[] a = new int[4];
        for (int i=0;i<4;i++) { a[i]=Integer.parseInt(p[i]); if(a[i]>255)return false; }
        return a[0]==10 || (a[0]==172 && a[1]>=16 && a[1]<=31) || (a[0]==192 && a[1]==168);
    }
    static JSONObject get(URI root,String path,String key) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(root.toString()+path).openConnection();
        try {
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);
            c.setRequestProperty("Accept","application/json");
            if(key!=null&&!key.isEmpty())c.setRequestProperty("X-Api-Key",key);
            if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>1000000)throw new IOException("Antwort zu groß");out.write(b,0,n);}
                return new JSONObject(out.toString("UTF-8"));
            }
        }finally{c.disconnect();}
    }
    static JSONObject read(String protocol,String address,String key) throws Exception {
        URI root=endpoint(address);
        if("moonraker".equals(protocol)||"snapmaker".equals(protocol)){
            JSONObject status=get(root,"/printer/objects/query?webhooks&extruder&heater_bed&print_stats&virtual_sdcard",key).getJSONObject("result").getJSONObject("status");
            return moonraker(status);
        }
        if("octoprint".equals(protocol))return octoprint(get(root,"/api/printer",key));
        throw new IOException("Nicht unterstützte Schnittstelle.");
    }
    static void number(JSONObject target,String field,JSONObject source,String key,double factor)throws JSONException{
        if(source==null)return;double n=source.optDouble(key,Double.NaN);
        if(Double.isFinite(n))target.put(field,n*factor);
    }
    static JSONObject moonraker(JSONObject s)throws JSONException{
        JSONObject out=new JSONObject(),hook=s.optJSONObject("webhooks"),job=s.optJSONObject("print_stats");
        String state=job==null?"":job.optString("state","");
        boolean ready=hook!=null&&"ready".equals(hook.optString("state"));
        out.put("online",ready?1:2);out.put("busy","printing".equals(state)?2:("paused".equals(state)?3:ready?1:-1));
        number(out,"nozzle",s.optJSONObject("extruder"),"temperature",1);
        number(out,"bed",s.optJSONObject("heater_bed"),"temperature",1);
        if("printing".equals(state)||"paused".equals(state))number(out,"progress",s.optJSONObject("virtual_sdcard"),"progress",100);
        return out;
    }
    static JSONObject octoprint(JSONObject s)throws JSONException{
        JSONObject out=new JSONObject(),state=s.optJSONObject("state"),flags=state==null?null:state.optJSONObject("flags"),temps=s.optJSONObject("temperature");
        boolean printing=flags!=null&&flags.optBoolean("printing"),paused=flags!=null&&flags.optBoolean("paused");
        boolean active=flags!=null&&(flags.optBoolean("operational")||printing||paused);
        out.put("online",active?1:2);out.put("busy",printing?2:paused?3:active?1:-1);
        if(temps!=null){number(out,"nozzle",temps.optJSONObject("tool0"),"actual",1);number(out,"bed",temps.optJSONObject("bed"),"actual",1);}
        return out;
    }
}