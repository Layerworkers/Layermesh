package de.farmmanager.app;
final class ReleaseInfo {
    final String version,page,apk;
    ReleaseInfo(String version,String page,String apk){this.version=version;this.page=page;this.apk=apk;}
    static String normalizeVersion(String s){
        return s!=null&&s.matches("v?[0-9]+\\.[0-9]+\\.[0-9]+")?s.replaceFirst("^v",""):"";
    }
    static boolean trusted(String url,String type){
        try{
            java.net.URI u=new java.net.URI(url);
            String p=u.getPath(),prefix="/Layerworkers/LayerMesh/releases/"+type+"/";
            return "https".equals(u.getScheme())&&"github.com".equalsIgnoreCase(u.getHost())&&u.getPort()==-1&&u.getUserInfo()==null&&u.getQuery()==null&&u.getFragment()==null&&p!=null&&p.regionMatches(true,0,prefix,0,prefix.length())&&p.length()>prefix.length();
        }catch(Exception e){return false;}
    }
    static ReleaseInfo parse(org.json.JSONObject j)throws java.io.IOException {
        String tag=normalizeVersion(j.optString("tag_name","")),page=j.optString("html_url","");
        if(j.optBoolean("draft")||j.optBoolean("prerelease")||!trusted(page,"tag"))throw new java.io.IOException("Kein gültiges öffentliches Release.");
        org.json.JSONArray a=j.optJSONArray("assets");String best="",download=null;
        if(a!=null)for(int i=0;i<a.length();i++){
            org.json.JSONObject asset=a.optJSONObject(i);if(asset==null)continue;
            String name=asset.optString("name"),url=asset.optString("browser_download_url");
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("Layer-Mesh-v([0-9]+\\.[0-9]+\\.[0-9]+)\\.apk").matcher(name);
            if(!m.matches()||!trusted(url,"download")||!url.endsWith("/"+name)||!"uploaded".equals(asset.optString("state","uploaded")))continue;
            String v=m.group(1);if(!tag.isEmpty()&&!tag.equals(v))continue;
            if(best.isEmpty()||newer(v,best)){best=v;download=url;}
        }
        if(download==null)throw new java.io.IOException("Release enthält keine passende Layer-Mesh-APK.");
        return new ReleaseInfo(best,page,download);
    }
    static boolean newer(String found,String installed){
        try{String[] a=normalizeVersion(found).split("\\."),b=normalizeVersion(installed).split("\\.");if(a.length!=3||b.length!=3)return false;
            for(int i=0;i<3;i++){int x=Integer.parseInt(a[i]),y=Integer.parseInt(b[i]);if(x!=y)return x>y;}
        }catch(Exception ignored){}return false;
    }
}
