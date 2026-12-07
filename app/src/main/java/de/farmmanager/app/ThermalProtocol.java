package de.farmmanager.app;

import java.io.ByteArrayOutputStream;

/** Experimental 384-dot Cat/Meow 51 78 raster format. Protocol facts:
 * https://opentlp.github.io/table-of-hardware/tiny.html
 * https://github.com/xome4ok/cat-printer/blob/main/gb01print.py
 * Independent implementation; no vendor SDK or third-party source copied.
 */
final class ThermalProtocol {
 static final int WIDTH=384, MAX_ROWS=640;
 static int crc(byte[] payload){
  int c=0;for(byte b:payload){c^=b&255;for(int i=0;i<8;i++)c=((c<<1)^((c&128)!=0?7:0))&255;}return c;
 }
 static byte[] frame(int cmd,byte[] payload){
  if(payload.length>65535)throw new IllegalArgumentException("Payload");
  byte[] result=new byte[8+payload.length];
  result[0]=0x51;result[1]=0x78;result[2]=(byte)cmd;result[4]=(byte)payload.length;result[5]=(byte)(payload.length>>8);
  System.arraycopy(payload,0,result,6,payload.length);
  result[result.length-2]=(byte)crc(payload);result[result.length-1]=(byte)255;return result;
 }
 static byte[] bytes(int... values){byte[] b=new byte[values.length];for(int i=0;i<b.length;i++)b[i]=(byte)values[i];return b;}
 static byte[] row(int[] pixels){
  if(pixels.length!=WIDTH)throw new IllegalArgumentException("Width");
  byte[] packed=new byte[WIDTH/8];
  for(int x=0;x<WIDTH;x++){
   int p=pixels[x],a=p>>>24,r=(p>>>16)&255,g=(p>>>8)&255,b=p&255;
   int lum=(299*r+587*g+114*b)/1000;lum=(lum*a+255*(255-a))/255;
   if(lum<128)packed[x/8]|=(byte)(1<<(x%8));
  }return packed;
 }
 static void append(ByteArrayOutputStream out,byte[] b){out.write(b,0,b.length);}
 static byte[] job(byte[][] rows){
  if(rows.length<1||rows.length>MAX_ROWS)throw new IllegalArgumentException("Height");
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  append(out,frame(0xA3,bytes(0)));
  append(out,frame(0xA4,bytes(0x33)));
  append(out,frame(0xA6,bytes(0xAA,0x55,0x17,0x38,0x44,0x5F,0x5F,0x5F,0x44,0x38,0x2C)));
  append(out,frame(0xAF,bytes(0xE0,0x2E))); // moderate energy, 12000
  append(out,frame(0xBE,bytes(0)));
  append(out,frame(0xBD,bytes(0x23)));
  for(byte[] r:rows){if(r.length!=48)throw new IllegalArgumentException("Row");append(out,frame(0xA2,r));}
  append(out,frame(0xA6,bytes(0xAA,0x55,0x17,0,0,0,0,0,0,0,0x17)));
  append(out,frame(0xBD,bytes(0x19)));
  append(out,frame(0xA1,bytes(48,0)));
  append(out,frame(0xA3,bytes(0)));
  return out.toByteArray();
 }
}
