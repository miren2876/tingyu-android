package app.tingyu.music;

/** Shared callbacks a native page can use without knowing MainActivity internals. */
interface NativePageHost {
    void nativeBack();
    void nativeOpen(NativeHomePolicy.Route route);
    void nativeControl(String op,int value);
    void nativeSeek(String track,int position);
    void nativeClassic(String fragment);
    void nativeToast(String text);
    void nativePlay(String id);
    void nativePlayTrack(Library.Track track);
    boolean nativeCrossSource();
    void nativeSetCrossSource(boolean enabled);
    String nativeWebDavStatus();
    String nativeReportStatus();
    void nativeWebDavSave(String json);
    void nativeWebDavPush();
    void nativeWebDavPull();
    boolean nativeWebDavScopes(int mask,int autoMask);
    void nativeWebDavAuto(boolean enabled);
    void nativeWebDavPrivacy(boolean protect);
    void nativeWebDavInterval(int minutes);
}
