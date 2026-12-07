package de.farmmanager.app;
import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;
public class ReleaseInfoTest {
 @Test public void actualReleaseCasingAndNonVersionTag()throws Exception{
  JSONObject a=new JSONObject().put("name","Layer-Mesh-v1.0.6.apk").put("state","uploaded").put("browser_download_url","https://github.com/Layerworkers/Layermesh/releases/download/Layermesh/Layer-Mesh-v1.0.6.apk");
  JSONObject j=new JSONObject().put("tag_name","Layermesh").put("html_url","https://github.com/Layerworkers/Layermesh/releases/tag/Layermesh").put("assets",new JSONArray().put(a));
  ReleaseInfo r=ReleaseInfo.parse(j);assertEquals("1.0.6",r.version);assertFalse(ReleaseInfo.newer(r.version,"1.0.6"));assertTrue(ReleaseInfo.newer("1.0.7",r.version));
  a.put("browser_download_url","https://github.com.evil.example/Layerworkers/Layermesh/releases/download/Layermesh/Layer-Mesh-v1.0.6.apk");try{ReleaseInfo.parse(j);fail();}catch(java.io.IOException expected){}
 }
}
