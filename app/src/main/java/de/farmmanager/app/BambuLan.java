package de.farmmanager.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;
import org.json.*;

final class BambuLan {
    static final int PORT=8883, MAX=1024*1024;
    static String fingerprint(X509Certificate certificate)throws Exception{
        byte[] d=MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
        StringBuilder s=new StringBuilder();for(byte b:d)s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();
    }
    static String ip(String address)throws Exception{
        URI u=PrinterAdapters.endpoint(address);
        if(!"https".equals(u.getScheme())||u.getPort()!=PORT||!PrinterAdapters.privateIpv4(u.getHost()))throw new IOException("Private IPv4-Adresse mit Port 8883 erforderlich.");
        return u.getHost();
    }
    static void validate(String serial,String access,String pin)throws IOException{
        if(serial==null||!serial.matches("[A-Za-z0-9]{6,32}")||access==null||!access.matches("[A-Za-z0-9]{8}")||pin==null||!pin.matches("[a-f0-9]{64}"))throw new IOException("Seriennummer, LAN-Code oder Zertifikat ungültig.");
    }
    static SSLSocket connect(String host,X509TrustManager trust)throws Exception{
        SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,new TrustManager[]{trust},new SecureRandom());
        SSLSocket socket=(SSLSocket)ssl.getSocketFactory().createSocket();
        try{socket.connect(new InetSocketAddress(host,PORT),5000);socket.setSoTimeout(5000);socket.startHandshake();return socket;}
        catch(Exception e){try{socket.close();}catch(Exception ignored){}throw e;}
    }
    static String probe(String address)throws Exception{
        final String[] observed={null};
        X509TrustManager capture=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("Client trust not supported");}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
                try{if(c==null||c.length==0)throw new CertificateException("No certificate");c[0].checkValidity();observed[0]=fingerprint(c[0]);}catch(Exception e){throw new CertificateException(e);}
                throw new CertificateException("Untrusted until explicitly confirmed");
            }
        };
        try(SSLSocket unused=connect(ip(address),capture)){throw new IOException("Unexpected handshake");}
        catch(SSLException expected){if(observed[0]!=null)return observed[0];throw expected;}
    }
    static X509TrustManager pinned(String pin){return new X509TrustManager(){
        public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("Client trust not supported");}
        public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
            try{if(c==null||c.length==0)throw new CertificateException("No certificate");c[0].checkValidity();
                if(!MessageDigest.isEqual(pin.getBytes(StandardCharsets.US_ASCII),fingerprint(c[0]).getBytes(StandardCharsets.US_ASCII)))throw new CertificateException("Certificate changed");
            }catch(Exception e){throw new CertificateException(e);}
        }
    };}
    static void str(DataOutputStream d,String s)throws IOException{byte[] bytes=s.getBytes(StandardCharsets.UTF_8);if(bytes.length>65535)throw new IOException("MQTT string");d.writeShort(bytes.length);d.write(bytes);}
    static void send(OutputStream out,int type,byte[] body)throws IOException{
        if(body.length>MAX)throw new IOException("MQTT packet too large");out.write(type);int n=body.length;
        do{int x=n%128;n/=128;if(n>0)x|=128;out.write(x);}while(n>0);out.write(body);out.flush();
    }
    static final class Packet{final int type;final byte[] data;Packet(int t,byte[] d){type=t;data=d;}}
    static Packet read(InputStream in)throws IOException{
        int type=in.read();if(type<0)throw new EOFException();int length=0,m=1;
        for(int i=0;i<4;i++){int b=in.read();if(b<0)throw new EOFException();length+=(b&127)*m;if(length>MAX)throw new IOException("MQTT packet too large");if((b&128)==0){byte[] data=new byte[length];new DataInputStream(in).readFully(data);return new Packet(type,data);}m*=128;}
        throw new IOException("Invalid MQTT packet");
    }
    static JSONObject status(JSONObject p)throws JSONException{
        JSONObject out=new JSONObject();String state=p.optString("gcode_state","");out.put("online",1);
        out.put("busy","RUNNING".equalsIgnoreCase(state)||"PREPARE".equalsIgnoreCase(state)?2:"PAUSE".equalsIgnoreCase(state)?3:"IDLE".equalsIgnoreCase(state)||"FINISH".equalsIgnoreCase(state)||"FAILED".equalsIgnoreCase(state)?1:-1);
        PrinterAdapters.number(out,"nozzle",p,"nozzle_temper",1);PrinterAdapters.number(out,"bed",p,"bed_temper",1);PrinterAdapters.number(out,"progress",p,"mc_percent",1);return out;
    }
    static JSONObject readStatus(String address,String serial,String access,String pin)throws Exception{
        validate(serial,access,pin);
        try(SSLSocket s=connect(ip(address),pinned(pin))){
            InputStream in=s.getInputStream();OutputStream out=s.getOutputStream();
            ByteArrayOutputStream buf=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(buf);
            str(d,"MQTT");d.writeByte(4);d.writeByte(0xc2);d.writeShort(15);str(d,"lm-"+java.util.UUID.randomUUID().toString().substring(0,16));str(d,"bblp");str(d,access);
            send(out,0x10,buf.toByteArray());Packet ack=read(in);
            if(ack.type!=0x20||ack.data.length!=2||ack.data[1]!=0)throw new IOException("MQTT login refused");
            buf.reset();d.writeShort(1);str(d,"device/"+serial+"/report");d.writeByte(0);send(out,0x82,buf.toByteArray());
            // Only request a telemetry snapshot, never a print or configuration command.
            buf.reset();str(d,"device/"+serial+"/request");d.write("{\"pushing\":{\"sequence_id\":\"1\",\"command\":\"pushall\"}}".getBytes(StandardCharsets.UTF_8));send(out,0x30,buf.toByteArray());
            JSONObject merged=new JSONObject();long deadline=System.nanoTime()+7_000_000_000L;
            while(System.nanoTime()<deadline){
                s.setSoTimeout((int)Math.max(1,Math.min(5000,(deadline-System.nanoTime())/1000000)));
                Packet packet;try{packet=read(in);}catch(SocketTimeoutException e){break;}
                if((packet.type&0xf0)!=0x30)continue;
                DataInputStream payload=new DataInputStream(new ByteArrayInputStream(packet.data));int n=payload.readUnsignedShort();if(n>packet.data.length-2)continue;
                byte[] topic=new byte[n];payload.readFully(topic);int qos=(packet.type>>1)&3;
                if(qos==1){int pid=payload.readUnsignedShort();send(out,0x40,new byte[]{(byte)(pid>>8),(byte)pid});}else if(qos!=0)continue;
                if(!("device/"+serial+"/report").equals(new String(topic,StandardCharsets.UTF_8)))continue;
                JSONObject print=new JSONObject(new String(payload.readAllBytes(),StandardCharsets.UTF_8)).optJSONObject("print");
                if(print==null)continue;java.util.Iterator<String> keys=print.keys();while(keys.hasNext()){String k=keys.next();merged.put(k,print.get(k));}
                if(merged.has("gcode_state")&&merged.has("nozzle_temper")&&merged.has("bed_temper"))break;
            }
            send(out,0xe0,new byte[0]);if(merged.length()==0)throw new IOException("Keine Statusdaten.");return status(merged);
        }
    }
}
