package de.farmmanager.app;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.JSONObject;
import java.io.*;
public class BambuLanTest{
 @Test public void packetRoundTrip()throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] d=new byte[300];BambuLan.send(out,0x30,d);
  BambuLan.Packet p=BambuLan.read(new ByteArrayInputStream(out.toByteArray()));assertEquals(0x30,p.type);assertArrayEquals(d,p.data);
 }
 @Test public void validPrivateEndpoint()throws Exception{assertEquals("192.168.1.50",BambuLan.ip("https://192.168.1.50:8883"));try{BambuLan.ip("https://8.8.8.8:8883");fail();}catch(IOException expected){}}
 @Test public void mapsStatus()throws Exception{JSONObject p=new JSONObject().put("gcode_state","RUNNING").put("nozzle_temper",215).put("bed_temper",60).put("mc_percent",44);JSONObject s=BambuLan.status(p);assertEquals(1,s.getInt("online"));assertEquals(2,s.getInt("busy"));assertEquals(44,s.getInt("progress"));}
}
