package app.tingyu.music;

/** Regression: featured KuGou playlists must keep a fetchable cover, not a literal {size}. */
public final class KugouCoverCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        // Shape returned by m.kugou.com/plist/index?json=true.
        String templeted="https://imgessl.kugou.com/soft/collection/{size}/20261112/20261112162009877870.jpg";
        check(PlatformCatalog.templateArt(templeted,240).equals("https://imgessl.kugou.com/soft/collection/240/20261112/20261112162009877870.jpg"),"cover template expands to a real size");
        check(PlatformCatalog.artUrl(templeted).isEmpty(),"a literal {size} URL can never be fetched (the old path)");
        check(PlatformCatalog.templateArt("https://p.qpic.cn/music_cover/x/600",240).equals("https://p.qpic.cn/music_cover/x/600"),"plain covers pass through unchanged");
        check(PlatformCatalog.templateArt("",240).isEmpty(),"missing covers stay empty");
        System.out.println("PASS: KuGou featured covers expand {size}; plain covers unchanged");
    }
}
