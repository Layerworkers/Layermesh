package de.farmmanager.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class VendorVaultTest {
 @Test public void sharedFormatMatchesIndependentVector() throws Exception {
  String id="test-user-123",password="Test-Passwort-123",raw="{\"mode\":\"browser\",\"token\":\"test-only\"}";
  String key=VendorVault.derive(id,password);
  assertEquals("Jtxlz5pc6BT7plR/ecsx2jv1M3n2sZFYX+8cQfH9SIM=",key);
  assertEquals(raw,VendorVault.decrypt(id,key,"v1.AAECAwQFBgcICQoL.FSt/Sy+nMtrv47p86jlAr6VW9A+/f5b6NjIK7+rb6qd2SuQPlvAnN5+xm3cEK/9QtOssumHt"));
  String sealed=VendorVault.encrypt(id,key,raw);
  assertEquals(raw,VendorVault.decrypt(id,key,sealed));
  assertNotEquals(sealed,VendorVault.encrypt(id,key,raw));
  try{VendorVault.decrypt("another-account",key,sealed);fail("Cross-account decryption must fail");}catch(java.security.GeneralSecurityException expected){}
 }
}
