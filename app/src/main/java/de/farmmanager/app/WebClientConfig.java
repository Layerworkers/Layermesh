package de.farmmanager.app;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;
final class WebClientConfig {
 static final String ORIGIN="https://cloud-universe.anycubic.com";
 final String appId, signingValue;
 WebClientConfig(String a,String b){appId=a;signingValue=b;}
 // Public web-client configuration, fetched only from the vendor's own public site.
 // No private account credentials or manufacturer client certificates are bundled.
 static String publicGet(String path,int max)throws Exception{
  URL url=new URL(ORIGIN+path);if(!"cloud-universe.anycubic.com".equals(url.getHost()))throw new IOException("Host");
  HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
  try{c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);
   c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36");
   if(c.getResponseCode()!=200)throw new IOException("Web-Konfiguration nicht erreichbar");
   ByteArrayOutputStream out=new ByteArrayOutputStream();
   try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Web-Datei zu groß");out.write(b,0,n);}}
   return out.toString("UTF-8");
  }finally{c.disconnect();}
 }
 static String fp(String s){int h=0x811c9dc5;for(int i=0;i<s.length();i++){h^=s.charAt(i);h*=0x01000193;}return String.format(java.util.Locale.ROOT,"%08x",h);}
 static WebClientConfig discover()throws Exception{
  String page=publicGet("/file",1000000);
  Matcher tags=Pattern.compile("(?i)<script[^>]+src\\s*=\\s*['\"]([^'\"]+)['\"]").matcher(page);
  java.util.LinkedHashSet<String> scripts=new java.util.LinkedHashSet<>();
  while(tags.find()){String p=tags.group(1);if(p.startsWith(ORIGIN))p=p.substring(ORIGIN.length());if(p.startsWith("js/"))p="/"+p;if(p.matches("/js/[A-Za-z0-9_.-]+\\.js(?:\\?[A-Za-z0-9_.=&%-]+)?"))scripts.add(p);}
  String a=null,b=null;int tried=0;
  // Recognize known public configuration in minified vendor bundles by fingerprints;
  // do not send speculative signatures or attempt multiple logins.
  for(String p:scripts){if(++tried>12)break;String src=publicGet(p,20000000);
   Matcher m=Pattern.compile("['\"]([A-Za-z0-9]{32})['\"]").matcher(src);
   while(m.find()){String v=m.group(1),hash=fp(v);if(hash.equals("5c9a393b"))a=v;if(hash.equals("7f0e0de3"))b=v;}
   if(a!=null&&b!=null)return new WebClientConfig(a,b);
   Matcher namedA=Pattern.compile("(?i)(?:\\bappid|\\bapp_id)\\s*['\"]?\\s*:\\s*['\"]([A-Za-z0-9]{32})['\"]").matcher(src);
   Matcher namedB=Pattern.compile("(?i)(?:\\bappsecret|\\bapp_secret)\\s*['\"]?\\s*:\\s*['\"]([A-Za-z0-9]{32})['\"]").matcher(src);
   if(namedA.find()&&namedB.find()){String aa=namedA.group(1),bb=namedB.group(1);if(!namedA.find()&&!namedB.find())return new WebClientConfig(aa,bb);}
  }
  throw new IOException("Öffentliche Web-Konfiguration nicht gefunden; Anycubic hat die Web-App möglicherweise geändert.");
 }
}