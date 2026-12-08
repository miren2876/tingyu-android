package app.tingyu.music;

import java.io.IOException;

public final class SourceVersionCheck {
    public static void main(String[] args)throws Exception{
        String lx="/**\n * @name example\n * @version v2.10.3\n * @updateURL https://example.com/source.js\n */\nthrow Error('not executed');";
        check(SourceVersions.version(lx,"lx").equals("v2.10.3"),"parse published LX version without executing the body");
        check(SourceVersions.header(lx,"updateUrl").equals("https://example.com/source.js"),"find explicit update file");
        check(SourceVersions.version("module.exports={platform:'咪咕',version:'1.3.0', search:()=>{throw Error()}};","musicfree").equals("1.3.0"),"read static MusicFree version");
        check(SourceVersions.version("const o={version:'1.0.0'};","lx").isEmpty(),"dependency version is not the LX version");
        check(SourceVersions.compare("2.10","2.9.9")>0&&SourceVersions.compare("2.0.0","v2.0") == 0,"numeric ordering");
        check(SourceVersions.compare("2.1.0","2.1.0-beta.9")>0&&SourceVersions.compare("2.1.0-beta.11","2.1.0-beta.9")>0,"stable and prerelease ordering");
        check(SourceVersions.compare("1.2.3+build.1","1.2.3+build.2")==0,"build labels don't trigger replacement");
        check(!SourceVersions.valid("latest")&&!SourceVersions.valid("2026/12/08"),"don't assume unknown version order");
        check(SourceVersions.url("https://example.com/source.js").getHost().equals("example.com"),"accept direct public HTTPS URL");
        for(String bad:new String[]{"http://example.com/source.js","https://example.com:80/file.js","https://u:p@example.com/source.js","https://example.com/source.js?token=x","https://127.0.0.1/file","https://router.lan/file#anchor"}){
            try{SourceVersions.url(bad);throw new AssertionError("accepted unsafe link");}catch(IOException expected){}
        }
        System.out.println("PASS: script versions, update headers, no downgrade, strict HTTPS update URL");
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
