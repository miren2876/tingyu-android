package app.tingyu.music;

import android.app.Activity;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class NativeChartsPage extends NativeBackupLayout {
    private final Activity activity;
    private final TextView status;
    private final Button reload;
    private final LinearLayout result;
    private final Consumer<CatalogSearch.Hit> open;
    private AudiusCatalog.Result shown;

    NativeChartsPage(Activity context,Runnable back,Runnable refresh,Consumer<CatalogSearch.Hit> detail){
        super(context,"听屿",back);activity=context;open=detail;
        body.setPadding(dp(20),dp(8),dp(20),dp(144));
        TextView title=heading("音乐榜单");title.setTextSize(32);append(body,title,8);
        append(body,note("来自网易云音乐的公开榜单。"),8);
        status=note("正在读取榜单…");status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);append(body,status,16);
        reload=button("刷新榜单",0,false,refresh);append(body,reload,8);
        result=column();result.setBackground(shape(SURFACE,20));append(body,result,16);
    }
    void bind(RecommendationFeed.State feed){
        AudiusCatalog.Result current=feed.reply==null?null:feed.reply.result;
        List<CatalogSearch.Hit> hits=current==null?Collections.emptyList():RecommendationFeed.lists(current,"netease");
        reload.setEnabled(!feed.loading);reload.setText(feed.loading?"读取中…":"刷新榜单");
        status.setText(feed.loading?"正在读取榜单…":!feed.error.isEmpty()?(hits.isEmpty()?"没有读到榜单：":"刷新失败，保留原榜单：")+feed.error:hits.isEmpty()?"暂无可浏览的榜单。":hits.size()+" 个公开榜单");
        if(shown==current)return;shown=current;result.removeAllViews();
        for(int i=0;i<hits.size();i++){
            CatalogSearch.Hit hit=hits.get(i);if(i>0)divider(result);
            LinearLayout row=row();row.setPadding(dp(12),dp(10),dp(12),dp(10));row.setMinimumHeight(dp(76));
            ImageView art=new ImageView(activity);art.setBackground(shape(ALT,12));art.setClipToOutline(true);art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            row.addView(art,new LayoutParams(dp(52),dp(52)));NativeDiscoverView.loadCover(activity,art,NativeDiscoverView.albumArt(hit));
            LinearLayout labels=column();TextView title=text(hit.title,16,TEXT);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);labels.addView(title);
            append(labels,note(hit.caption),4);LayoutParams lp=new LayoutParams(0,-2,1);lp.setMarginStart(dp(12));row.addView(labels,lp);
            row.addView(icon(R.drawable.ic_chevron,MUTED),new LayoutParams(dp(18),dp(18)));
            row.setOnClickListener(v->open.accept(hit));row.setFocusable(true);result.addView(row);
        }
    }
}
