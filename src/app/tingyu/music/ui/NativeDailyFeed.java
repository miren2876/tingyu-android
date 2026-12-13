package app.tingyu.music;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

/** Binds the shared recommendation cache to one native daily-list visit. */
final class NativeDailyFeed {
    private final Activity activity;
    private final NativeRecommendations recommendations;
    private final java.util.function.Consumer<String> notice;
    private NativePlaylistPage active;
    private String source="";
    NativeDailyFeed(Activity activity,NativeRecommendations feeds,java.util.function.Consumer<String> notice){
        this.activity=activity;recommendations=feeds;this.notice=notice;
    }
    void show(NativePlaylistPage page){
        if(active==page)return;
        active=page;source="";readPreference(page);
    }
    void reload(NativePlaylistPage page){
        if(active!=page){show(page);return;}
        if(source.isEmpty())readPreference(page);else load(page,true);
    }
    private void readPreference(NativePlaylistPage page){
        page.loading();recommendations.settings(prefs->{
            if(active!=page)return;displaySource(page,prefs.daily);load(page,"local".equals(source));
        },error->{if(active==page)page.failed(error);});
    }
    void choose(NativePlaylistPage page){
        if(active!=page||source.isEmpty())return;
        View anchor=page.recommendationSourceAnchor();if(anchor==null)return;
        LinearLayout content=new LinearLayout(activity);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(8),dp(8),dp(8),dp(8));
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xffffffff);bg.setCornerRadius(dp(18));content.setBackground(bg);content.setElevation(dp(10));
        TextView title=text("每日推荐来源",16,0xff19202b,true);title.setPadding(dp(10),dp(6),dp(10),0);content.addView(title);
        TextView note=text("只改变每日推荐，不影响当前播放",12,0xff596575,false);note.setPadding(dp(10),dp(3),dp(10),dp(6));content.addView(note);
        ScrollView scroller=new ScrollView(activity);scroller.setVerticalScrollBarEnabled(false);scroller.addView(content,new LinearLayout.LayoutParams(-1,-2));
        final PopupWindow popup=new PopupWindow(scroller,dp(280),dp(360),true);popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));popup.setOutsideTouchable(true);popup.setElevation(dp(10));
        for(String key:keys()){
            boolean on=key.equals(source);LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(44));row.setPadding(dp(10),0,dp(10),0);
            GradientDrawable rowBg=new GradientDrawable();rowBg.setColor(on?0xffdbe8ff:0xffffffff);rowBg.setCornerRadius(dp(12));row.setBackground(rowBg);
            TextView label=text(RecommendationFeed.name(key),14,on?0xff2e5bc7:0xff19202b,on);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            ImageView check=new ImageView(activity);check.setImageResource(R.drawable.ic_check_white);check.setColorFilter(0xff2e5bc7);check.setVisibility(on?View.VISIBLE:View.INVISIBLE);row.addView(check,new LinearLayout.LayoutParams(dp(16),dp(16)));
            row.setOnClickListener(v->{popup.dismiss();if(key.equals(source))return;page.enableRecommendationSource(false);recommendations.changeSource(true,key,()->{if(active!=page)return;displaySource(page,key);load(page,"local".equals(key));},error->{if(active==page){page.enableRecommendationSource(true);notice.accept(error);}});});
            content.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        popup.showAsDropDown(anchor,anchor.getWidth()-dp(280),dp(4));
    }
    private static String[] keys(){String[] base=new String[RecommendationFeed.PROVIDERS.size()+1];base[0]="local";for(int i=0;i<RecommendationFeed.PROVIDERS.size();i++)base[i+1]=RecommendationFeed.PROVIDERS.get(i);return base;}
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private TextView text(String value,int size,int color,boolean bold){TextView view=new TextView(activity);view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setIncludeFontPadding(false);if(bold)view.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);return view;}
    private void displaySource(NativePlaylistPage page,String selected){
        source=selected;page.resetRecommendation(RecommendationFeed.name(selected));page.enableRecommendationSource(true);
    }
    void libraryChanged(NativePlaylistPage page){if(active==page&&"local".equals(source))load(page,false);}
    void accountChanged(NativePlaylistPage page){
        if(active!=page||!"netease".equals(source))return;
        displaySource(page,source);load(page,false);
    }
    private void load(NativePlaylistPage page,boolean refresh){
        String key=source;
        recommendations.load(key,true,refresh,value->{
            if(active!=page||!key.equals(source))return;
            if(value.reply!=null){
                AudiusCatalog.Result item=value.reply.result;
                String art=item.cover;if(art.isEmpty()&&!item.tracks.isEmpty())art=item.tracks.get(0).artwork;
                page.bindBrowse(item.title,item.tracks,art,value.reply.note);
            }
            if(value.loading)page.loading();
            else if(!value.error.isEmpty())page.failed((value.tracks().isEmpty()?"":"刷新失败，保留上一批：")+value.error);
        });
    }
}
