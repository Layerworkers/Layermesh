package de.farmmanager.app;
import org.json.*;
import java.util.*;
final class AceTelemetry {
 static String text(JSONObject obj,String... keys){
  for(String k:keys){Object raw=obj.opt(k);if(raw instanceof String){String s=((String)raw).trim();if(!s.isEmpty()&&!s.equalsIgnoreCase("null"))return s.substring(0,Math.min(s.length(),120));}}
  return "";
 }
 static String color(JSONObject slot){
  JSONArray rgb=slot.optJSONArray("color");
  if(rgb==null){JSONArray group=slot.optJSONArray("color_group");if(group!=null)rgb=group.optJSONArray(0);}
  if(rgb==null||rgb.length()<3)return "";
  int r=rgb.optInt(0,-1),g=rgb.optInt(1,-1),b=rgb.optInt(2,-1);
  if(r<0||r>255||g<0||g>255||b<0||b>255)return "";
  return String.format(Locale.ROOT,"#%02x%02x%02x",r,g,b);
 }
 static JSONArray read(JSONObject info)throws JSONException{
  Object raw=info.opt("multi_color_box");List<JSONObject> boxes=new ArrayList<>();
  if(raw instanceof JSONObject)boxes.add((JSONObject)raw);
  else if(raw instanceof JSONArray){JSONArray a=(JSONArray)raw;for(int i=0;i<a.length()&&i<16;i++){JSONObject b=a.optJSONObject(i);if(b!=null)boxes.add(b);}}
  boxes.sort(Comparator.comparingInt(b->b.optInt("id",0)));
  JSONArray out=new JSONArray();int boxIndex=0;
  for(JSONObject box:boxes){
   JSONArray slots=box.optJSONArray("slots");if(slots==null){boxIndex++;continue;}
   for(int i=0;i<slots.length()&&i<16;i++){
    JSONObject s=slots.optJSONObject(i);if(s==null)continue;int index=s.optInt("index",-1);if(index<0||index>3)continue;
    int edit=s.optInt("edit_status",-1);
    JSONObject item=new JSONObject();item.put("index",boxIndex*4+index);item.put("box",boxIndex+1);item.put("slot",index+1);item.put("boxId",box.optInt("id",boxIndex));item.put("empty",edit==2);item.put("tagRead",edit==0);item.put("manual",edit==1);item.put("loaded",s.optInt("status",-1)==5);
    if(edit!=2){
     String material=text(s,"type","material_type","material"),brand=text(s,"brand","manufacturer","vendor"),sku=text(s,"sku"),name=text(s,"name","color_name","colour_name");
     if(brand.isEmpty()&&material.toLowerCase(Locale.ROOT).startsWith("anycubic ")){brand="Anycubic";material=material.substring(9).trim();}
     item.put("material",material);item.put("brand",brand);item.put("sku",sku);item.put("name",name);item.put("color",color(s));
     // Zero is ambiguous on first-generation ACE. Never interpret it as an empty spool.
     double percent=s.optDouble("consumables_percent",Double.NaN);
     if(Double.isFinite(percent)&&percent>0&&percent<=100)item.put("remainingPercent",percent);
    }
    out.put(item);
   }boxIndex++;
  }
  return out;
 }
}