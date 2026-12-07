package de.farmmanager.app;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class PrinterAdaptersTest {
 @Test public void privateAddresses()throws Exception{
  assertTrue(PrinterAdapters.privateIpv4("192.168.1.50"));
  assertTrue(PrinterAdapters.privateIpv4("172.16.0.2"));
  assertFalse(PrinterAdapters.privateIpv4("172.32.0.2"));
  assertFalse(PrinterAdapters.privateIpv4("127.0.0.1"));
  assertEquals("http://192.168.1.50:7125",PrinterAdapters.endpoint("http://192.168.1.50:7125/").toString());
  try{PrinterAdapters.endpoint("http://example.org");fail();}catch(java.io.IOException expected){}
 }
 @Test public void moonrakerStatus()throws Exception{
  JSONObject s=new JSONObject("{\"webhooks\":{\"state\":\"ready\"},\"print_stats\":{\"state\":\"printing\"},\"extruder\":{\"temperature\":205.5},\"heater_bed\":{\"temperature\":60},\"virtual_sdcard\":{\"progress\":0.4}}");
  JSONObject r=PrinterAdapters.moonraker(s);assertEquals(1,r.getInt("online"));assertEquals(2,r.getInt("busy"));assertEquals(205.5,r.getDouble("nozzle"),0.001);assertEquals(40,r.getDouble("progress"),0.001);
 }
 @Test public void octoprintStatus()throws Exception{
  JSONObject r=PrinterAdapters.octoprint(new JSONObject("{\"state\":{\"flags\":{\"operational\":true,\"paused\":true}},\"temperature\":{\"tool0\":{\"actual\":200},\"bed\":{\"actual\":55}}}"));assertEquals(3,r.getInt("busy"));assertEquals(55,r.getInt("bed"));
 }
}