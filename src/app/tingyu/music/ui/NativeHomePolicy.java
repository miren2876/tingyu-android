package app.tingyu.music;

/** The classic surface is a deliberate compatibility choice, not a way to seed storage. */
final class NativeHomePolicy {
    private NativeHomePolicy() {}

    enum Launch { NATIVE, CLASSIC, READ_LEGACY, RECOVER }
    static Launch launch(boolean restoreClassic,boolean readable,boolean exists){
        if(!readable)return Launch.RECOVER;
        if(!exists)return Launch.READ_LEGACY;
        return restoreClassic?Launch.CLASSIC:Launch.NATIVE;
    }

    enum Route {
        HOME("home"), SEARCH("search"), DAILY("playlist/daily"), DISCOVER("discover"), LIBRARY("library"),
        IMPORT("sync"), RECENT("playlist/recent"), LIKES("playlist/likes"), CHARTS("charts"),
        ROAM("discover/roam"), PLAYER("player"), QUEUE("player/queue"), SETTINGS("settings"), STORAGE("storage"), ACCOUNTS("accounts"), SOURCES("sources"), PLAY_REPORTING("play-reporting"), WEBDAV("webdav"), DOWNLOADS("downloads"), WEBDAV_SCOPE("backup-scope/webdav"), SCAN("scan"), LOCAL_BACKUP("backup/local"), LOCAL_BACKUP_SCOPE("backup-scope/local"), LOCAL("playlist/local"), OWNED_PLAYLIST("playlist/owned"), PUBLIC_DETAIL("playlist/browse");
        final String fragment;
        Route(String fragment) { this.fragment = fragment; }
    }
}
