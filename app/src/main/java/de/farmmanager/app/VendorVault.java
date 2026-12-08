package de.farmmanager.app;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.util.Base64;
final class VendorVault {
 private static byte[] aad(String id){return ("layer-mesh:anycubic:v1:"+id).getBytes(StandardCharsets.UTF_8);}
 static String derive(String id,String password)throws Exception{
  PBEKeySpec p=new PBEKeySpec(password.toCharArray(),aad(id),600000,256);
  try{return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(p).getEncoded());}finally{p.clearPassword();}
 }
 static String encrypt(String id,String key,String record)throws Exception{
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");byte[] iv=new byte[12];new java.security.SecureRandom().nextBytes(iv);
  c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(Base64.getDecoder().decode(key),"AES"),new GCMParameterSpec(128,iv));c.updateAAD(aad(id));
  return "v1."+Base64.getEncoder().encodeToString(iv)+"."+Base64.getEncoder().encodeToString(c.doFinal(record.getBytes(StandardCharsets.UTF_8)));
 }
 static String decrypt(String id,String key,String envelope)throws Exception{
  String[] p=envelope.split("\\.",-1);if(p.length!=3||!p[0].equals("v1"))throw new java.io.IOException("Sitzungsformat ungültig.");
  byte[] iv=Base64.getDecoder().decode(p[1]);if(iv.length!=12)throw new java.io.IOException("Nonce ungültig.");
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(Base64.getDecoder().decode(key),"AES"),new GCMParameterSpec(128,iv));c.updateAAD(aad(id));
  return new String(c.doFinal(Base64.getDecoder().decode(p[2])),StandardCharsets.UTF_8);
 }
}
