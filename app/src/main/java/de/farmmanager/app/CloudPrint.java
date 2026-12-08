package de.farmmanager.app;

import org.json.*;
import java.io.IOException;
import java.util.*;

final class CloudPrint {
    private CloudPrint() {}
    static boolean id(String s){try{return s!=null&&s.matches("[1-9][0-9]{0,18}")&&Long.parseLong(s)>0;}catch(Exception e){return false;}}
    static String text(JSONObject o,String k,String fallback){String s=o.optString(k,fallback);return s.substring(0,Math.min(250,s.length()));}
    static JSONObject object(Object v){if(v instanceof JSONObject)return (JSONObject)v;if(v instanceof String)try{return new JSONObject((String)v);}catch(Exception ignored){}return new JSONObject();}
    static JSONArray array(Object v){if(v instanceof JSONArray)return (JSONArray)v;if(v instanceof String)try{return new JSONArray((String)v);}catch(Exception ignored){}return new JSONArray();}
    static JSONArray names(JSONObject f){
        Object raw=f.opt("printer_names");JSONArray src=array(raw),out=new JSONArray();
        for(int i=0;i<src.length()&&i<50;i++){Object v=src.opt(i);String n=v instanceof JSONObject?text((JSONObject)v,"name",""):v instanceof String?(String)v:"";if(!n.isEmpty())out.put(n.substring(0,Math.min(200,n.length())));}
        if(out.length()==0&&raw instanceof String){String s=((String)raw).trim();if(!s.isEmpty()&&!s.startsWith("[")&&!s.startsWith("{")&&!s.equals("null"))out.put(s.substring(0,Math.min(200,s.length())));}
        return out;
    }
    static String normalize(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+"," ").trim().replaceFirst("^anycubic ","");}
    static String model(String s){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?:^| )(kobra (?:[234](?: max| plus| pro| neo| combo| v2)?|s1(?: combo)?|neo|go|max|plus))(?: |$)").matcher(normalize(s));
        return m.find()?m.group(1).replaceFirst(" combo$",""):"";
    }
    static String compatibility(String model,String profile,JSONArray names){
        String m=model(model),p=model(profile);
        if(!m.isEmpty()&&!p.isEmpty()&&!m.equals(p))return "mismatch";
        boolean exact=false,other=false;
        for(int i=0;i<names.length();i++){String n=names.optString(i,""),k=model(n);
            if(normalize(model).equals(normalize(n))||(!m.isEmpty()&&m.equals(k)))exact=true;
            else if(!m.isEmpty()&&!k.isEmpty())other=true;
        }
        if(other&&!exact)return "mismatch";
        return exact||(!m.isEmpty()&&m.equals(p))||(!profile.isEmpty()&&normalize(model).equals(normalize(profile)))?"match":"unknown";
    }
    static String thumbnailUrl(String raw){
        try{
            if(raw==null||raw.length()>4096)return "";
            java.net.URI u=new java.net.URI(raw);
            if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getFragment()!=null||(u.getPort()!=-1&&u.getPort()!=443)||u.getRawPath()==null||u.getRawPath().length()<2)return "";
            return Arrays.asList("cloud-slice-prod.s3.us-east-2.amazonaws.com","workbentch.s3.us-east-2.amazonaws.com","workbench.s3.us-east-2.amazonaws.com").contains(u.getHost())?u.toASCIIString():"";
        }catch(Exception e){return "";}
    }
    static JSONObject summary(JSONObject f)throws JSONException{
        JSONObject out=new JSONObject().put("id",f.optString("id","")).put("gcodeId",f.optString("gcode_id","")).put("name",text(f,"old_filename",text(f,"filename","Druckdatei"))).put("models",names(f)).put("material",text(f,"material_name",""));
        String thumbnail=thumbnailUrl(f.optString("thumbnail",""));if(!thumbnail.isEmpty())out.put("thumbnail",thumbnail);
        for(String k:new String[]{"estimate","size","supplies_usage","size_x","size_y","size_z","layer_height"}){double n=f.optDouble(k,Double.NaN);if(Double.isFinite(n)&&n>=0)out.put(k,n);}
        return out;
    }
    static JSONArray colors(JSONObject detail)throws Exception{
        JSONArray src=array(object(detail.opt("slice_param")).opt("paint_infos")),out=new JSONArray();Set<Integer> seen=new HashSet<>();
        if(src.length()>64)throw new IOException("Zu viele Filamentfarben.");
        for(int i=0;i<src.length();i++){JSONObject r=src.optJSONObject(i);if(r==null)throw new IOException("Ungültige Filamentdaten.");int idx=r.optInt("paint_index",-1);String mat=text(r,"material_type","");
            if(idx<0||idx>255||!seen.add(idx)||mat.isEmpty())throw new IOException("Unvollständige Filamentdaten.");
            JSONObject c=new JSONObject().put("index",idx).put("material",mat);double g=r.optDouble("filament_used",Double.NaN);if(Double.isFinite(g)&&g>=0)c.put("grams",g);
            JSONArray rgb=array(r.opt("paint_color"));if(rgb.length()<3)rgb=array(r.opt("color"));
            if(rgb.length()>=3&&validRgb(rgb))c.put("color",new JSONArray().put(rgb.getInt(0)).put(rgb.getInt(1)).put(rgb.getInt(2)));out.put(c);
        }return out;
    }
    static boolean validRgb(JSONArray a){for(int i=0;i<3;i++){int v=a.optInt(i,-1);if(v<0||v>255)return false;}return true;}
    static JSONArray rgb(String c)throws IOException{if(!c.matches("#[0-9a-fA-F]{6}"))throw new IOException("ACE-Farbe fehlt.");return new JSONArray().put(Integer.parseInt(c.substring(1,3),16)).put(Integer.parseInt(c.substring(3,5),16)).put(Integer.parseInt(c.substring(5,7),16));}
    static String material(String s){return s.trim().toUpperCase(Locale.ROOT).replaceFirst("^ANYCUBIC\\s+","");}
    static JSONObject order(String printer,String file,JSONArray colors,JSONArray slots,JSONArray chosen,boolean ace)throws Exception{
        if(!id(printer)||!id(file))throw new IOException("Ungültige Datei- oder Drucker-ID.");
        if(colors.length()==0)throw new IOException("Slicer-Filamentdaten fehlen. Datei in Anycubic prüfen.");
        JSONObject ams=null;
        if(ace){if(chosen.length()!=colors.length())throw new IOException("Für jede Farbe einen ACE-Platz wählen.");
            JSONArray mapping=new JSONArray();Set<Integer> used=new HashSet<>();
            for(int i=0;i<colors.length();i++){
                JSONObject c=colors.getJSONObject(i),slot=null;int index=chosen.optInt(i,-1);
                for(int k=0;k<slots.length();k++){JSONObject candidate=slots.optJSONObject(k);if(candidate!=null&&candidate.optInt("index",-2)==index){slot=candidate;break;}}
                if(index<0||slot==null||slot.optBoolean("empty",true)||!slot.optBoolean("loaded",false)||!used.add(index))throw new IOException("ACE-Platz fehlt, ist leer oder doppelt gewählt.");
                String mat=c.getString("material");if(!material(mat).equals(material(slot.optString("material",""))))throw new IOException("ACE-Material passt nicht zur Druckdatei.");
                double grams=c.optDouble("grams",Double.NaN);if(!Double.isFinite(grams)||grams<0)throw new IOException("Filamentverbrauch fehlt.");
                JSONArray a=rgb(slot.optString("color","")),b=c.optJSONArray("color");
                mapping.put(new JSONObject().put("ams_index",index).put("paint_index",c.getInt("index")).put("material_type",mat).put("filament_used",grams).put("ams_color",a).put("paint_color",b==null?a:b));
            }
            ams=new JSONObject().put("use_ams",true).put("ams_box_mapping",mapping);
        }else if(chosen.length()!=0||colors.length()!=1)throw new IOException("Mehrfarbige Datei benötigt ACE-Zuordnung.");
        JSONObject data=new JSONObject().put("filetype",0).put("file_key","").put("file_name","")
            .put("task_settings",new JSONObject().put("ai_detect",0).put("camera_timelapse",0))
            .put("file_id",Long.parseLong(file)).put("hollow_param",JSONObject.NULL).put("is_delete_file",0).put("matrix","").put("project_type",1)
            .put("punching_param",JSONObject.NULL).put("slice_param",JSONObject.NULL).put("slice_size",JSONObject.NULL).put("template_id",0);
        return new JSONObject().put("order_id",1).put("printer_id",Long.parseLong(printer)).put("project_id",0).put("data",data).put("ams_info",ams==null?JSONObject.NULL:ams).put("settings",JSONObject.NULL);
    }
}