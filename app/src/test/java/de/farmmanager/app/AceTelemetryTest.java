package de.farmmanager.app;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class AceTelemetryTest {
 @Test public void handlesSingleBoxAndEmptyRfid()throws Exception{
  JSONObject info=new JSONObject("{\"multi_color_box\":{\"id\":1,\"slots\":[{\"index\":0,\"sku\":\"A123\",\"type\":\"Anycubic PLA\",\"color\":[255,12,0],\"edit_status\":0,\"status\":5},{\"index\":1,\"sku\":\"old\",\"type\":\"PLA\",\"edit_status\":2}]}}");
  JSONArray a=AceTelemetry.read(info);assertEquals(2,a.length());JSONObject s=a.getJSONObject(0);assertEquals("Anycubic",s.getString("brand"));assertEquals("PLA",s.getString("material"));assertEquals("#ff0c00",s.getString("color"));assertTrue(s.getBoolean("tagRead"));assertTrue(s.getBoolean("loaded"));assertTrue(a.getJSONObject(1).getBoolean("empty"));assertFalse(a.getJSONObject(1).has("material"));
 }
 @Test public void multipleBoxesAndMissingFields()throws Exception{
  JSONArray a=AceTelemetry.read(new JSONObject("{\"multi_color_box\":[{\"id\":2,\"slots\":[{\"index\":3,\"type\":\"PETG\",\"edit_status\":1}]},{\"id\":1,\"slots\":[{\"index\":0,\"color_group\":[[0,255,1,255]]}]}]}"));
  assertEquals(2,a.length());assertEquals(0,a.getJSONObject(0).getInt("index"));assertEquals("#00ff01",a.getJSONObject(0).getString("color"));assertEquals(7,a.getJSONObject(1).getInt("index"));assertTrue(a.getJSONObject(1).getBoolean("manual"));assertEquals("",a.getJSONObject(1).getString("brand"));
  assertEquals(0,AceTelemetry.read(new JSONObject()).length());
 }
}