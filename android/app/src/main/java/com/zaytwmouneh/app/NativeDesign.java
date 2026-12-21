package com.zaytwmouneh.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.HashMap;

/** Shared native brand system. No remote fonts, webpages, or layout dependencies. */
final class NativeDesign {
    static final int GREEN=0xff24543a, DEEP=0xff123b29, CREAM=0xfffffcf5, PAPER=0xfffffefa, INK=0xff22281f,
        MUTED=0xff596052, GOLD=0xffe9bf60, LINE=0xffe8e5da, SOFT=0xffe6eddf, SURFACE=0xfff3f0e9,
        HARVEST=0xffd6a441, TERRA=0xffb95232, POMEGRANATE=0xff7d253b, SAGE=0xffdce5ce;
    static final int HEADER_IVORY=0xfffffcf5, HEADER_GREEN=0xff143d2b, HEADER_GOLD=0xffc5a36a, HEADER_SAGE=0xffe8eee4, HEADER_LINE=0xffe9dec8, CHAMPAGNE=0xfff4e3bd;
    private static final HashMap<String,Typeface> fonts=new HashMap<>();
    private NativeDesign(){}
    // Let the brand header extend behind the phone's status icons, without obscuring any controls.
    static void edgeToEdge(Window window){
        int sdk=android.os.Build.VERSION.SDK_INT;
        View decor=window.getDecorView();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(sdk>=26?Color.TRANSPARENT:DEEP);
        if(sdk>=29){window.setStatusBarContrastEnforced(false);window.setNavigationBarContrastEnforced(false);}
        if(sdk>=30){
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller=decor.getWindowInsetsController();
            if(controller!=null)controller.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS|WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS|WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            else decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                @Override public void onViewAttachedToWindow(View v){
                    WindowInsetsController attached=v.getWindowInsetsController();
                    if(attached!=null)attached.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS|WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS|WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                    v.removeOnAttachStateChangeListener(this);
                }
                @Override public void onViewDetachedFromWindow(View v){}
            });
        }else{
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(sdk>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    static final class EdgeFrame extends FrameLayout{
        private final Paint insetPaint=new Paint();
        EdgeFrame(Context c){super(c);setBackgroundColor(PAPER);setWillNotDraw(false);insetPaint.setColor(HEADER_IVORY);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            c.drawRect(0,0,getWidth(),getPaddingTop(),insetPaint);
        }
    }
    static ImageView circleImage(Context c){
        ImageView logo=new ImageView(c){
            private final Path mask=new Path();
            @Override protected void onDraw(Canvas canvas){
                int save=canvas.save();mask.reset();
                mask.addCircle(getWidth()/2f,getHeight()/2f,Math.min(getWidth(),getHeight())/2f,Path.Direction.CW);
                canvas.clipPath(mask);super.onDraw(canvas);canvas.restoreToCount(save);
            }
        };
        GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(PAPER);
        logo.setBackground(circle);
        logo.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setOval(0,0,v.getWidth(),v.getHeight());}});
        logo.setClipToOutline(true);logo.setScaleType(ImageView.ScaleType.CENTER_CROP);return logo;
    }
    static ImageView roundLogo(Context c){
        ImageView logo=circleImage(c);logo.setImageResource(R.drawable.app_icon);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);return logo;
    }
    static GradientDrawable circle(int fill,int stroke,int thickness){
        GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(fill);
        if(stroke!=0)circle.setStroke(thickness,stroke);return circle;
    }
    static boolean motion(){return android.os.Build.VERSION.SDK_INT<26||android.animation.ValueAnimator.areAnimatorsEnabled();}
    static void fadeImage(View v){if(!motion())return;v.animate().cancel();v.setAlpha(.55f);v.animate().alpha(1f).setDuration(260).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
    static void pop(View v){if(!motion())return;v.animate().cancel();v.setScaleX(.87f);v.setScaleY(.87f);v.animate().scaleX(1f).scaleY(1f).setDuration(210).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}
    static int dp(Context c,float v){return Math.round(c.getResources().getDisplayMetrics().density*v);}
    static synchronized Typeface font(boolean bold,boolean arabic){
        String key=(arabic?"ar":"latin")+(bold?"bold":"regular");Typeface cached=fonts.get(key);if(cached!=null)return cached;
        // Explicit platform typefaces keep brand typography coherent even on devices with decorative UI fonts.
        // No font files are redistributed. Android still supplies fallback glyphs and text scaling.
        String[] paths=arabic?(bold?new String[]{"NotoSansArabic-Bold.ttf","NotoNaskhArabic-Bold.ttf","NotoNaskhArabicUI-Bold.ttf"}:new String[]{"NotoSansArabic-Regular.ttf","NotoNaskhArabic-Regular.ttf","NotoNaskhArabicUI-Regular.ttf"}):(bold?new String[]{"Roboto-Medium.ttf","Roboto-Bold.ttf","Roboto-Regular.ttf"}:new String[]{"Roboto-Regular.ttf"});
        Typeface result=null;
        for(String name:paths)try{File f=new File("/system/fonts/"+name);if(f.isFile()){result=Typeface.createFromFile(f);break;}}catch(RuntimeException ignored){}
        if(result==null)result=Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL);
        fonts.put(key,result);return result;
    }
    static boolean arabic(CharSequence t){if(t==null)return false;for(int i=0;i<t.length();i++){char c=t.charAt(i);if(c>=0x0600&&c<=0x06ff)return true;}return false;}
    private static synchronized Typeface brand(Context c,String face,boolean bold){
        String key=face+"-"+bold;
        if(fonts.containsKey(key))return fonts.get(key);
        try{
            String file="native/fonts/"+face+(face.equals("arabic")&&bold?"-bold":"")+".ttf";
            Typeface result;
            if(android.os.Build.VERSION.SDK_INT>=26&&!face.equals("arabic"))
                result=new Typeface.Builder(c.getAssets(),file).setFontVariationSettings("'wght' "+(bold?600:400)).build();
            else result=Typeface.createFromAsset(c.getAssets(),file);
            if(result!=null){fonts.put(key,result);return result;}
        }catch(RuntimeException ignored){}
        return font(bold,face.equals("arabic"));
    }
    static void appear(View v){
        if(android.os.Build.VERSION.SDK_INT>=26&&!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        v.animate().cancel();v.setAlpha(.90f);v.setTranslationY(dp(v.getContext(),3));
        v.animate().alpha(1f).translationY(0).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    static GradientDrawable wash(Context c,int start,int end,int radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});
        d.setCornerRadius(dp(c,radius));return d;
    }
    static Typeface brandPrice(Context c,boolean ar){return brand(c,ar?"arabic":"body",true);}
    static void style(TextView v,boolean bold,boolean ar){boolean title=bold&&!ar&&v.getTextSize()/v.getResources().getDisplayMetrics().scaledDensity>=19.9f;
        v.setTypeface(brand(v.getContext(),ar?"arabic":title?"display":"body",bold));
        v.setIncludeFontPadding(ar);if(!ar&&bold)v.setLetterSpacing(title?0:-.008f);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);}
    static ProgressBar progress(Context c,int max,int value,int color,int track){
        ProgressBar bar=new ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1,max));bar.setProgress(Math.max(0,Math.min(max,value)));
        bar.setProgressTintList(ColorStateList.valueOf(color));bar.setProgressBackgroundTintList(ColorStateList.valueOf(track));
        return bar;
    }
    static GradientDrawable photoPlaceholder(Context c){
        return wash(c,0xfff4efe5,0xffe9e2d4,12);
    }
    static LinearLayout skeleton(Context c){
        LinearLayout lines=new LinearLayout(c);lines.setOrientation(LinearLayout.VERTICAL);
        for(int width:new int[]{-1,-1,108}){
            View strip=new View(c);strip.setBackground(shape(c,SURFACE,7,0));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width<0?-1:dp(c,width),dp(c,12));lp.bottomMargin=dp(c,8);lines.addView(strip,lp);
        }
        lines.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return lines;
    }
    static GradientDrawable shape(Context c,int fill,int radius,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(c,radius));if(stroke!=0)d.setStroke(dp(c,1),stroke);return d;}
    static RippleDrawable ripple(Context c,int fill,int radius,int stroke){return new RippleDrawable(ColorStateList.valueOf(fill==GREEN||fill==DEEP?0x28ffffff:0x1b12452b),shape(c,fill,radius,stroke),null);}
    static void action(View v,String description,Runnable r,int fill,int radius,int stroke){v.setBackground(ripple(v.getContext(),fill,radius,stroke));v.setContentDescription(description);v.setClickable(true);v.setFocusable(true);v.setOnClickListener(w->{w.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);r.run();});}
    static void headerTypeface(TextView v,boolean ar){
        v.setTypeface(brand(v.getContext(),ar?"arabic":"display",false));v.setIncludeFontPadding(ar);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
    }
    static View headerDivider(Context c){View v=new View(c);v.setBackgroundColor(HEADER_LINE);v.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(c,1)));return v;}
    static View divider(Context c){View v=new View(c);v.setBackgroundColor(LINE);v.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(c,1)));return v;}
    static FrameLayout iconButton(Context c,String icon,String desc,Runnable action,int bg,int fg){
        FrameLayout f=new FrameLayout(c);Icon v=new Icon(c,icon,fg);FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(c,23),dp(c,23),Gravity.CENTER);f.addView(v,p);action(f,desc,action,bg,15,0);return f;
    }
    static FrameLayout circleButton(Context c,String icon,String desc,Runnable action,int bg,int fg){
        FrameLayout f=iconButton(c,icon,desc,action,bg,fg);
        f.setBackground(new RippleDrawable(ColorStateList.valueOf(0x25ffffff),circle(bg,0,0),null));return f;
    }
    static final class CartButton extends FrameLayout{
        final TextView badge;final String desc;private int count;
        CartButton(Context c,String description,Runnable tap){super(c);desc=description;setBackground(ripple(c,HEADER_SAGE,16,0));Icon icon=new Icon(c,"bag",HEADER_GREEN);FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(c,24),dp(c,24),Gravity.CENTER);addView(icon,ip);
            badge=new TextView(c);badge.setTextSize(10);badge.setTextColor(DEEP);style(badge,true,false);badge.setGravity(Gravity.CENTER);badge.setMinWidth(dp(c,17));badge.setPadding(dp(c,3),0,dp(c,3),0);badge.setBackground(shape(c,GOLD,10,0));
            FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(-2,dp(c,17),Gravity.TOP|Gravity.END);bp.setMargins(dp(c,2),dp(c,2),dp(c,2),0);addView(badge,bp);action(this,description,tap,HEADER_SAGE,16,0);setCount(0);}
        void setCount(int n){
            boolean added=n>count&&isAttachedToWindow();count=n;
            badge.setText(n>99?"99+":String.valueOf(Math.max(0,n)));badge.setVisibility(n>0?VISIBLE:GONE);setContentDescription(desc+" · "+n);
            if(added&&(android.os.Build.VERSION.SDK_INT<26||android.animation.ValueAnimator.areAnimatorsEnabled())){
                badge.animate().cancel();badge.setScaleX(.82f);badge.setScaleY(.82f);
                badge.animate().scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            }
        }
    }
    /** Vector icons drawn in Android Canvas for native scaling and accessibility. */
    static final class Icon extends View{
        final String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(Context c,String n,int color){super(c);name=n;p.setColor(color);p.setStrokeWidth(1.75f);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void path(Canvas c,float... pts){Path a=new Path();a.moveTo(pts[0],pts[1]);for(int i=2;i<pts.length;i+=2)a.lineTo(pts[i],pts[i+1]);c.drawPath(a,p);}
        protected void onDraw(Canvas c){super.onDraw(c);float size=Math.min(getWidth(),getHeight());c.save();c.translate((getWidth()-size)/2,(getHeight()-size)/2);c.scale(size/24,size/24);
            switch(name){
                case "heart": {
                    Path a=new Path();a.moveTo(12,21);a.cubicTo(7,17,2,13,2,8);
                    a.cubicTo(2,2,9,1,12,6);a.cubicTo(15,1,22,2,22,8);a.cubicTo(22,13,17,17,12,21);
                    c.drawPath(a,p);break;
                }
                case "list":c.drawRoundRect(4,3,20,21,3,3,p);path(c,7,9,8.5f,10.5f,11,7);path(c,13,9,17,9);path(c,7,15,8.5f,16.5f,11,13);path(c,13,15,17,15);break;
                case "truck":path(c,2,17,2,6,14,6,14,17,9,17);path(c,14,10,19,10,22,14,22,17,20,17);c.drawCircle(6,17,2.5f,p);c.drawCircle(17,17,2.5f,p);break;
                case "store":path(c,4,11,4,21,20,21,20,11);path(c,2,10,5,3,19,3,22,10,2,10);path(c,10,21,10,15,14,15,14,21);break;
                case "menu": for(int i=6;i<=18;i+=6)c.drawLine(4,i,20,i,p);break;
                case "back": if(getLayoutDirection()==LAYOUT_DIRECTION_RTL)path(c,9,5,16,12,9,19);else path(c,15,5,8,12,15,19);break;
                case "chevron": if(getLayoutDirection()==LAYOUT_DIRECTION_RTL)path(c,14,6,8,12,14,18);else path(c,10,6,16,12,10,18);break;
                case "down":path(c,6,9,12,15,18,9);break;
                case "close":path(c,6,6,18,18);path(c,18,6,6,18);break;
                case "plus":c.drawLine(5,12,19,12,p);c.drawLine(12,5,12,19,p);break;
                case "minus":c.drawLine(5,12,19,12,p);break;
                case "search":c.drawCircle(10.5f,10.5f,6,p);c.drawLine(15,15,20,20,p);break;
                case "bag":path(c,5,8,19,8,21,21,3,21,5,8);c.drawArc(8,2,16,12,180,180,false,p);break;
                case "home":path(c,3,11,12,3,21,11,21,21,15,21,15,15,9,15,9,21,3,21,3,11);break;
                case "shop":for(int x=3;x<=13;x+=10)for(int y=3;y<=13;y+=10)c.drawRoundRect(x,y,x+8,y+8,1.5f,1.5f,p);break;
                case "account":c.drawCircle(12,7,4,p);c.drawArc(4,12,20,28,180,180,false,p);break;
                case "points":case "leaf":{Path a=new Path();a.moveTo(4,20);a.cubicTo(1,8,11,2,21,3);a.cubicTo(22,14,15,22,4,20);c.drawPath(a,p);c.drawLine(4,20,16,8,p);break;}
                case "gift":c.drawRoundRect(3,9,21,21,2,2,p);path(c,2,9,2,5,22,5,22,9,2,9);c.drawLine(12,5,12,21,p);c.drawOval(6,2,12,5,p);c.drawOval(12,2,18,5,p);break;
                case "book":path(c,3,4,10,4,12,7,14,4,21,4,21,20,14,20,12,22,10,20,3,20,3,4);c.drawLine(12,7,12,22,p);break;
                case "phone":{Path a=new Path();a.moveTo(5,3);a.lineTo(9,7);a.lineTo(7,10);a.quadTo(10,15,14,17);a.lineTo(17,14);a.lineTo(21,18);a.quadTo(18,23,14,21);a.quadTo(3,16,3,7);a.close();c.drawPath(a,p);break;}
                case "pin":{Path a=new Path();a.moveTo(12,22);a.cubicTo(8,17,4,12,4,8);a.cubicTo(4,0,20,0,20,8);a.cubicTo(20,12,16,17,12,22);c.drawPath(a,p);c.drawCircle(12,8,2.5f,p);break;}
                case "trash":path(c,5,6,19,6);path(c,8,6,8,3,16,3,16,6);path(c,7,6,8,21,16,21,17,6);c.drawLine(12,10,12,17,p);break;
                case "shield":{Path a=new Path();a.moveTo(12,2);a.lineTo(21,6);a.lineTo(20,13);a.quadTo(18,19,12,22);a.quadTo(6,19,4,13);a.lineTo(3,6);a.close();c.drawPath(a,p);path(c,8,12,11,15,16,9);break;}
                case "share":c.drawCircle(6,12,3,p);c.drawCircle(18,5,3,p);c.drawCircle(18,19,3,p);path(c,9,11,15,6);path(c,9,13,15,18);break;
                case "sort":path(c,4,6,20,6);path(c,7,12,17,12);path(c,10,18,14,18);break;
                case "check":path(c,4,12,9,17,20,6);break;
                case "clock":c.drawCircle(12,12,9,p);path(c,12,6,12,12,16,14);break;
                default:c.drawCircle(12,12,9,p);c.drawLine(12,10,12,17,p);c.drawCircle(12,7,0.6f,p);break;
            }c.restore();
        }
    }
}
