package app.tingyu.music;
import org.json.JSONArray;
public final class SourceSubscriptionCheck {
 public static void main(String[] args)throws Exception{
  JSONArray rows=SourceSubscriptions.parse("{\"plugins\":[{\"name\":\"one\",\"url\":\"a.js\"},{\"url\":\"a.js\"},{\"url\":\"javascript:bad\"},{\"url\":\"http://example.org/b.js\"}]}","https://example.org/sub/main.json");
  if(rows.length()!=1||!rows.getJSONObject(0).getString("url").equals("https://example.org/sub/a.js"))throw new AssertionError("subscription URL/dedup boundary");
  try{SourceSubscriptions.parse("{\"plugins\":[]}","");throw new AssertionError("empty accepted");}catch(java.io.IOException expected){}
  System.out.println("PASS subscription relative URLs, duplicate filtering, unsafe protocols and empty list");
 }
}
