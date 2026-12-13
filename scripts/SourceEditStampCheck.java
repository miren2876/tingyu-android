package app.tingyu.music;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class SourceEditStampCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        Object present=new Object();
        SourceEditStamp seen=new SourceEditStamp(present,"script-a","same code & hosts","sealed variable A","a,b","true");
        check(seen.matches(new SourceEditStamp(present,"script-a","same code & hosts","sealed variable A","a,b","true")),"same installed instance and configuration accepted");
        check(!seen.matches(new SourceEditStamp(present,"script-b","same code & hosts","sealed variable A","a,b","true")),"target id cannot change");
        check(!seen.matches(new SourceEditStamp(present,"script-a","changed link or script","sealed variable A","a,b","true")),"new record rejects old approval");
        check(!seen.matches(new SourceEditStamp(present,"script-a","same code & hosts","sealed variable B","a,b","true")),"changing encrypted settings invalidates approval");
        check(!seen.matches(new SourceEditStamp(present,"script-a","same code & hosts","sealed variable A","b,a","true"))
            &&!seen.matches(new SourceEditStamp(present,"script-a","same code & hosts","sealed variable A","a,b","false")),"order and enabled state included");
        check(!seen.matches(new SourceEditStamp(new Object(),"script-a","same code & hosts","sealed variable A","a,b","true")),"removal and identical reinstall do not reuse an older approval");
        check(!new SourceEditStamp(present,"ab","c").matches(new SourceEditStamp(present,"a","bc"))
            &&!new SourceEditStamp(present,"a",null).matches(new SourceEditStamp(present,"a","")),"field boundaries and missing keys are exact");
        Set<String> old=new LinkedHashSet<>(Arrays.asList("publisher.example","media.example"));
        Set<String> reviewed=SourceEditStamp.keepHosts(old,Collections.singleton("publisher.example"));
        check(reviewed.equals(old)&&reviewed!=old,"a new candidate keeps the entire approved set without editing the original");
        try{SourceEditStamp.keepHosts(old,Collections.singleton("unlisted.example"));throw new AssertionError("unapproved host expansion accepted");}
        catch(IOException rejected){check(SourceEditStamp.HOSTS_CHANGED.equals(rejected.getMessage()),"explicit domain rejection");}
        String near="/*\n * @version 2.1.0\n */\nmodule.exports={version:'2.1.0'};";
        check(SourceVersions.compare(SourceVersions.version(near,"musicfree"),"2.0.9")>0,"versions can be read without executing code");
        check(SourceVersions.compare("2.0.9","2.1.0")<0&&SourceVersions.compare("2.1.0","v2.1") == 0,"check distinguishes older and equal versions");
        check("publisher.example".equals(SourceVersions.url("https://publisher.example/source.js").getHost()),"approved public update address format");
        try{SourceVersions.url("https://publisher.example/source.js?fixture=1");throw new AssertionError("parameterized address accepted");}
        catch(IOException expected){}
        System.out.println("PASS native source edits: exact script/config instance, immutable domain scope, static version and public update links.");
    }
}
