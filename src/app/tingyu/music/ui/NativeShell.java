package app.tingyu.music;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/** One Activity-level shell: content swaps, player bar and tab bar stay alive. */
final class NativeShell extends FrameLayout {
    private static final int SURFACE=0xffffffff, MUTED=0xff596575, PRIMARY=0xff2e5bc7, TINT=0xffe8efff;
    private final FrameLayout content;
    private final NativePlayerBar player;
    private NativeHomePolicy.Route route;
    private final LinearLayout tabs;
    private final View[] tabCells=new View[3];
    private final LinearLayout[] tabInners=new LinearLayout[3];
    private final Consumer<NativeHomePolicy.Route> navigate;

    NativeShell(Context context, Consumer<NativeHomePolicy.Route> navigate, Consumer<String> control) {
        super(context);
        this.navigate=navigate;
        setFitsSystemWindows(true);
        setBackgroundColor(0xfff7f7f9);
        content=new FrameLayout(context);
        addView(content,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        player=new NativePlayerBar(context,navigate,control);
        FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(MATCH_PARENT,dp(64),Gravity.BOTTOM);
        pp.setMargins(dp(12),0,dp(12),dp(68));
        addView(player,pp);
        tabs=new LinearLayout(context);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(dp(24),dp(2),dp(24),dp(4));
        tabs.setBackgroundColor(0xfff8f9fb);
        addTab(0,"听音乐",R.drawable.ic_nav_home,NativeHomePolicy.Route.HOME);
        addTab(1,"发现",R.drawable.ic_nav_discover,NativeHomePolicy.Route.DISCOVER);
        addTab(2,"我的",R.drawable.ic_nav_library,NativeHomePolicy.Route.LIBRARY);
        FrameLayout.LayoutParams tp=new FrameLayout.LayoutParams(MATCH_PARENT,dp(64),Gravity.BOTTOM);
        addView(tabs,tp);
    }

    void setPage(View page, NativeHomePolicy.Route tab){
        content.removeAllViews();
        content.addView(page,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        route=tab;select(tab);
    }
    NativeHomePolicy.Route currentRoute(){return getParent()!=null?route:null;}
    void bindPlayback(Library.Track track,String status,long position,long duration){player.bind(track,status,position,duration);}
    void setChromeVisible(boolean visible){player.setVisibility(visible?VISIBLE:GONE);tabs.setVisibility(visible?VISIBLE:GONE);}
    private void addTab(int index,String label,int icon,NativeHomePolicy.Route route){
        FrameLayout cell=new FrameLayout(getContext());
        LinearLayout inner=new LinearLayout(getContext());inner.setOrientation(LinearLayout.VERTICAL);inner.setGravity(Gravity.CENTER);inner.setMinimumWidth(dp(64));inner.setMinimumHeight(dp(48));
        ImageView image=new ImageView(getContext());image.setImageResource(icon);image.setColorFilter(MUTED);image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        inner.addView(image,new LinearLayout.LayoutParams(dp(22),dp(22)));
        TextView text=new TextView(getContext());text.setText(label);text.setTextSize(12);text.setTextColor(MUTED);text.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);lp.topMargin=dp(2);inner.addView(text,lp);
        cell.addView(inner,new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.CENTER));
        cell.setFocusable(true);cell.setOnClickListener(v->navigate.accept(route));
        tabs.addView(cell,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        tabCells[index]=cell;tabInners[index]=inner;
    }
    private void select(NativeHomePolicy.Route route){
        int selected=route==NativeHomePolicy.Route.HOME||route==NativeHomePolicy.Route.DAILY||route==NativeHomePolicy.Route.SEARCH||route==NativeHomePolicy.Route.PUBLIC_DETAIL||route==NativeHomePolicy.Route.CHARTS?0:route==NativeHomePolicy.Route.DISCOVER?1:
            route==NativeHomePolicy.Route.LIBRARY||route==NativeHomePolicy.Route.LOCAL||route==NativeHomePolicy.Route.OWNED_PLAYLIST
            ||route==NativeHomePolicy.Route.LIKES||route==NativeHomePolicy.Route.RECENT||route==NativeHomePolicy.Route.DOWNLOADS?2:-1;
        for(int i=0;i<tabInners.length;i++){
            LinearLayout inner=tabInners[i];if(inner==null)continue;
            boolean on=i==selected;
            inner.setBackground(on?round(TINT,20):null);
            View icon=inner.getChildAt(0);if(icon instanceof ImageView)((ImageView)icon).setColorFilter(on?PRIMARY:MUTED);
            View label=inner.getChildAt(1);if(label instanceof TextView)((TextView)label).setTextColor(on?PRIMARY:MUTED);
        }
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private static final int MATCH_PARENT=FrameLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=FrameLayout.LayoutParams.WRAP_CONTENT;
}
