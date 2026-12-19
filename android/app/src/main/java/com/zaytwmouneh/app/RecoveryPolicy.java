package com.zaytwmouneh.app;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
final class RecoveryPolicy {
    private RecoveryPolicy() {}
    static boolean isAborted(CharSequence text) {
        if(text==null)return false;
        String s=text.toString().toUpperCase(Locale.ROOT);
        return s.contains("ERR_ABORTED")||s.contains("ERR_CANCELED")||s.contains("ERR_CANCELLED");
    }
    private static URI parse(String s) {
        if(s==null)return null;
        try{return URI.create(s);}catch(IllegalArgumentException e){return null;}
    }
    private static String lower(String s){return s==null?null:s.toLowerCase(Locale.ROOT);}
    private static int port(URI u){return u.getPort()==-1 && "https".equalsIgnoreCase(u.getScheme())?443:u.getPort();}
    private static String path(URI u){String p=u.getRawPath();return p==null||p.isEmpty()?"/":p;}
    static boolean sameRequest(String first,String next){
        URI a=parse(first), b=parse(next);
        return a!=null&&b!=null&&Objects.equals(lower(a.getScheme()),lower(b.getScheme()))&&
            Objects.equals(lower(a.getHost()),lower(b.getHost()))&&port(a)==port(b)&&
            Objects.equals(a.getRawUserInfo(),b.getRawUserInfo())&&Objects.equals(path(a),path(b))&&
            Objects.equals(a.getRawQuery(),b.getRawQuery());
    }
    static boolean safePublicPage(String url){
        URI u=parse(url);
        if(u==null||!"https".equalsIgnoreCase(u.getScheme())||u.getRawUserInfo()!=null||
            u.getRawQuery()!=null||u.getRawFragment()!=null||port(u)!=443)return false;
        String host=lower(u.getHost());
        if(!"zaytwmouneh.com".equals(host)&&!"www.zaytwmouneh.com".equals(host))return false;
        return path(u).matches("/(?:(?:ar|fr)(?:/|$))?(?:(?:shop|catalogue|olive-oil|honey|mouneh|spices|zaatar|pickles|olives|about|recipes|gift)/?|product/[A-Za-z0-9_-]+/?)?");
    }
    static boolean isHome(String url){
        URI u=parse(url);return safePublicPage(url)&&u!=null&&path(u).matches("/(?:(?:ar|fr)/?)?");
    }
    static boolean canRecover(long previous,long now){
        return previous<0||now-previous>=90000L;
    }
}
