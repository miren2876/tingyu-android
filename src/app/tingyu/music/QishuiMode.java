package app.tingyu.music;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class QishuiMode {
    static final QishuiMode DEFAULT=new QishuiMode("默认模式","公开推荐 · 无需登录","",false);
    static final QishuiMode PERSONAL=new QishuiMode("按我的口味","需已验证的汽水账号","",true);
    final String title,description,scene;
    final boolean personal;
    private QishuiMode(String title,String description,String scene,boolean personal){this.title=title;this.description=description;this.scene=scene;this.personal=personal;}
    String key(){return personal?(scene.isEmpty()?"personal":"scene-"+scene):scene.isEmpty()?"default":"scene-"+scene;}
    QishuiMode forAccount(){return new QishuiMode(title,"汽水账号 · 个性化推荐",scene,true);}
    static boolean validScene(String scene){return scene!=null&&scene.matches("[0-9]{0,10}")&&(scene.isEmpty()||Long.parseLong(scene)<=Integer.MAX_VALUE);}
    static List<QishuiMode> modes(JSONArray rows){
        Map<String,QishuiMode> unique=new LinkedHashMap<>();
        unique.put(DEFAULT.key(),DEFAULT);unique.put(PERSONAL.key(),PERSONAL);
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String scene=row.optString("id"),title=Library.label(row.optString("title"),"",40);
            if(scene.isEmpty()||!validScene(scene)||title.isEmpty())continue;
            scene=String.valueOf(Integer.parseInt(scene));
            QishuiMode mode=new QishuiMode(title,Library.label(row.optString("group"),"公开场景 · 无需登录",40),scene,false);
            unique.putIfAbsent(mode.key(),mode);
        }
        return new ArrayList<>(unique.values());
    }
}
