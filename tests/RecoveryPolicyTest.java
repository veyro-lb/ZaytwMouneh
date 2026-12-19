package com.zaytwmouneh.app;
public final class RecoveryPolicyTest {
    private static void check(boolean result,String text){if(!result)throw new AssertionError(text);}
    public static void main(String[] args){
        String h="https://zaytwmouneh.com";
        check(RecoveryPolicy.sameRequest(h+"/shop#abc", h+"/shop"),"fragment does not define main request");
        check(RecoveryPolicy.sameRequest(h, "https://ZAYTWMOUNEH.com:443/"),"normalized origin");
        check(!RecoveryPolicy.sameRequest(h+"/shop",h+"/checkout"),"obsolete page cannot hide new page");
        check(!RecoveryPolicy.sameRequest(h+"/shop?a=1",h+"/shop?a=2"),"query sensitive");
        check(RecoveryPolicy.isAborted("net::ERR_ABORTED"),"cancelled nav nonfatal");
        check(!RecoveryPolicy.isAborted("net::ERR_INTERNET_DISCONNECTED"),"actual network error");
        for(String route:new String[]{"/","/ar","/fr/","/shop","/ar/shop","/fr/product/zaatar","/honey"})check(RecoveryPolicy.safePublicPage(h+route),"allow public "+route);
        for(String route:new String[]{"/checkout","/ar/checkout","/account","/fr/order","/admin","/shop?token=x","/shop#token","/product/../checkout"})check(!RecoveryPolicy.safePublicPage(h+route),"no replay "+route);
        check(!RecoveryPolicy.safePublicPage("https://zaytwmouneh.com.evil.org/shop"),"trusted hostname only");
        check(RecoveryPolicy.isHome(h+"/ar/")&&!RecoveryPolicy.isHome(h+"/shop"),"home fallback");
        check(RecoveryPolicy.canRecover(-1,0)&&!RecoveryPolicy.canRecover(0,89999)&&RecoveryPolicy.canRecover(0,90000),"bounded recovery");
        System.out.println("PASS: navigation cancellation, stale callbacks, safe public recovery, no private replay, cooldown");
    }
}
