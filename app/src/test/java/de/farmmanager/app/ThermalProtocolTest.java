package de.farmmanager.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class ThermalProtocolTest {
 @Test public void qualityFrameAndCrc(){assertArrayEquals(ThermalProtocol.bytes(0x51,0x78,0xA4,0,1,0,0x32,0x9E,0xFF),ThermalProtocol.frame(0xA4,ThermalProtocol.bytes(0x32)));}
 @Test public void packedPixels(){int[] p=new int[384];java.util.Arrays.fill(p,0xFFFFFFFF);p[0]=0xFF000000;p[7]=0xFF000000;p[8]=0xFF000000;p[9]=0;byte[] r=ThermalProtocol.row(p);assertEquals(48,r.length);assertEquals(0x81,r[0]&255);assertEquals(1,r[1]);}
 @Test public void boundedJob(){byte[] job=ThermalProtocol.job(new byte[2][48]);int offset=0,rows=0;while(offset<job.length){assertEquals(0x51,job[offset]&255);assertEquals(0x78,job[offset+1]&255);int n=(job[offset+4]&255)+((job[offset+5]&255)<<8);byte[] payload=java.util.Arrays.copyOfRange(job,offset+6,offset+6+n);assertEquals(ThermalProtocol.crc(payload),job[offset+6+n]&255);assertEquals(255,job[offset+7+n]&255);if((job[offset+2]&255)==0xA2){rows++;assertEquals(48,n);}offset+=n+8;}assertEquals(2,rows);}
 @Test(expected=IllegalArgumentException.class) public void rejectsLong(){ThermalProtocol.job(new byte[641][48]);}
}
