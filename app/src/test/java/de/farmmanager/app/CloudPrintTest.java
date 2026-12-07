package de.farmmanager.app;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class CloudPrintTest {
 @Test public void models()throws Exception{
  assertEquals("match",CloudPrint.compatibility("Kobra 4","Anycubic Kobra 4 0.4 nozzle",new JSONArray()));
  assertEquals("mismatch",CloudPrint.compatibility("Kobra 4","Anycubic Kobra S1",new JSONArray()));
  assertEquals("unknown",CloudPrint.compatibility("Kobra 4","",new JSONArray()));
  assertEquals("mismatch",CloudPrint.compatibility("Kobra 4 Max","Kobra 4",new JSONArray()));
 }
 @Test public void cloudOrder()throws Exception{
  JSONArray colors=new JSONArray("[{\"index\":0,\"material\":\"PLA\",\"grams\":8.5}]");
  JSONObject o=CloudPrint.order("123","456",colors,new JSONArray(),new JSONArray(),false);
  assertEquals(1,o.getInt("order_id"));assertEquals(456,o.getJSONObject("data").getLong("file_id"));assertEquals(0,o.getJSONObject("data").getInt("is_delete_file"));assertTrue(o.isNull("ams_info"));
 }
 @Test public void aceMapping()throws Exception{
  JSONArray c=new JSONArray("[{\"index\":0,\"material\":\"PLA\",\"grams\":8.5}]"),s=new JSONArray("[{\"index\":1,\"material\":\"PLA\",\"loaded\":true,\"empty\":false,\"color\":\"#ff0000\"}]");
  JSONObject o=CloudPrint.order("1","2",c,s,new JSONArray("[1]"),true);
  assertEquals(1,o.getJSONObject("ams_info").getJSONArray("ams_box_mapping").getJSONObject(0).getInt("ams_index"));
  try{CloudPrint.order("1","2",c,s,new JSONArray("[3]"),true);fail();}catch(java.io.IOException expected){}
 }
}