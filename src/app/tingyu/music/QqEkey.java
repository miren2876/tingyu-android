package app.tingyu.music;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

/** 用 QQ 音乐登录态调官方 GetEVkey 取 ekey；没有登录态时返回空。 */
final class QqEkey {
    private static final String PREFS = "qqmusic";
    private static final String API = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) QQMusic/19";

    private QqEkey() {}

    static boolean configured(Context context) {
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return !p.getString("uin", "").isEmpty() && !p.getString("authst", "").isEmpty();
    }

    static void save(Context context, String uin, String authst) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("uin", uin == null ? "" : uin.trim())
            .putString("authst", authst == null ? "" : authst.trim())
            .apply();
    }

    static String uin(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("uin", "");
    }

    /**
     * 取 ekey。filename 必须带 .mgg/.mflac 后缀，songtype 固定 1（加密资源）。
     * 失败返回空字符串，原因写进诊断日志。
     */
    static String fetch(Context context, String mid, String filename) {
        if (mid == null || mid.isEmpty() || filename == null || filename.isEmpty()) return "";
        if (!configured(context)) {
            Diagnostics.log("qmc", "未配置 QQ 音乐登录态，无法取 ekey");
            return "";
        }
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String uin = p.getString("uin", "");
        String authst = p.getString("authst", "");
        String loginType = p.getString("loginType", "3");
        try {
            JSONObject comm = new JSONObject()
                .put("authst", authst).put("ct", "19").put("cv", "1859")
                .put("uin", uin).put("tmeLoginType", loginType);
            JSONObject param = new JSONObject()
                .put("filename", new JSONArray().put(filename))
                .put("guid", "10000")
                .put("songmid", new JSONArray().put(mid))
                .put("songtype", new JSONArray().put(1))
                .put("uin", uin)
                .put("loginflag", 1)
                .put("platform", "20")
                .put("ctx", 1);
            JSONObject req1 = new JSONObject()
                .put("module", "music.vkey.GetEVkey").put("method", "CgiGetEVkey").put("param", param);
            JSONObject payload = new JSONObject().put("comm", comm).put("req_1", req1);
            java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("User-Agent", UA);
            PublicHttps.Data got = PublicHttps.post(API, null, headers, payload.toString(), 256 * 1024, "application/json", true);
            JSONObject body = new JSONObject(got.utf8());
            JSONObject data = body.optJSONObject("req_1") == null ? null : body.optJSONObject("req_1").optJSONObject("data");
            JSONArray info = data == null ? null : data.optJSONArray("midurlinfo");
            JSONObject first = info == null || info.length() == 0 ? null : info.optJSONObject(0);
            String ekey = first == null ? "" : first.optString("ekey", "");
            if (!ekey.isEmpty()) {
                Diagnostics.log("qmc", "GetEVkey 成功，ekey " + ekey.length() + " 字符");
                return ekey;
            }
            Diagnostics.log("qmc", "GetEVkey 未返回 ekey（retcode=" + (data == null ? "?" : data.optInt("retcode")) + "）");
            return "";
        } catch (Exception e) {
            Diagnostics.log("qmc", "GetEVkey 失败: " + PublicHttps.message(e, ""));
            return "";
        }
    }
}
