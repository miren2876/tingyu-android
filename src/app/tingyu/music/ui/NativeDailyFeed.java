package app.tingyu.music;

import android.app.Activity;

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
        NativeDiscoverView.chooseSource(activity,"每日推荐来源",source,key->{
            if(key.equals(source))return;
            page.enableRecommendationSource(false);
            recommendations.changeSource(true,key,()->{
                if(active!=page)return;
                displaySource(page,key);load(page,"local".equals(key));
            },error->{if(active==page){page.enableRecommendationSource(true);notice.accept(error);}});
        });
    }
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
