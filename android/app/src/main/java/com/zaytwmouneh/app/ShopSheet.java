package com.zaytwmouneh.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.zaytwmouneh.app.NativeDesign.*;

final class ShopSheet extends Dialog {
    private final Context ctx;
    private final boolean rtl;
    private final String lang;
    private final LinearLayout shell,body;
    private final TextView title;
    private final Map<Integer,TextView> buttons=new HashMap<>();
    private final ArrayList<View> rows=new ArrayList<>();
    private View custom;
    private final ScrollView scroll;
    private int d(int x){return dp(ctx,x);}
    private String t(String en,String ar,String fr){return rtl?ar:"fr".equals(lang)?fr:en;}
    private LinearLayout column(){
        LinearLayout l=new LinearLayout(ctx);l.setOrientation(LinearLayout.VERTICAL);return l;
    }
    private TextView text(CharSequence label,int size,int color,boolean bold){
        TextView v=new TextView(ctx);v.setText(label);v.setTextSize(size);v.setTextColor(color);
        style(v,bold,rtl||arabic(label));v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return v;
    }
    private LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    ShopSheet(Context context,String language){
        super(context);ctx=context;lang=language;rtl="ar".equals(lang);requestWindowFeature(Window.FEATURE_NO_TITLE);
        shell=column();shell.setLayoutDirection(rtl?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
        shell.setBackground(shape(ctx,PAPER,26,0));shell.setPadding(d(18),d(12),d(18),d(16));
        if(ctx.getResources().getConfiguration().screenWidthDp<600){
            View grip=new View(ctx);grip.setBackground(shape(ctx,0xffbac6b6,3,0));
            LinearLayout.LayoutParams handle=lp(d(42),d(5));handle.gravity=Gravity.CENTER_HORIZONTAL;
            shell.addView(grip,handle);
            shell.setOnTouchListener(new View.OnTouchListener(){
                float start;
                public boolean onTouch(View v,MotionEvent e){
                    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){start=e.getRawY();return e.getY()<d(36);}
                    float delta=Math.max(0,e.getRawY()-start);
                    if(e.getActionMasked()==MotionEvent.ACTION_MOVE)v.setTranslationY(delta);
                    else if(e.getActionMasked()==MotionEvent.ACTION_UP&&delta>d(76))dismiss();
                    else v.animate().translationY(0).setDuration(140).start();
                    return true;
                }
            });
        }
        LinearLayout bar=new LinearLayout(ctx);bar.setGravity(Gravity.CENTER_VERTICAL);
        title=text("",23,DEEP,true);title.setPadding(d(3),d(6),d(5),d(6));
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(iconButton(ctx,"close",t("Close","إغلاق","Fermer"),this::dismiss,SOFT,GREEN),lp(d(48),d(48)));
        shell.addView(bar);
        body=column();body.setPadding(0,d(10),0,d(6));
        scroll=new ScrollView(ctx);scroll.addView(body);scroll.setVerticalScrollBarEnabled(false);
    }
    ShopSheet heading(CharSequence s){title.setText(s);super.setTitle(s);return this;}
    ShopSheet setMessage(CharSequence s){
        TextView v=text(s,16,INK,false);v.setLineSpacing(d(3),1.05f);v.setPadding(d(4),d(4),d(4),d(12));body.addView(v);return this;
    }
    ShopSheet setView(View v){custom=v;return this;}
    ShopSheet setItems(CharSequence[] labels,DialogInterface.OnClickListener listener){return options(labels,-1,listener,null,null);}
    ShopSheet setSingleChoiceItems(CharSequence[] labels,int selected,DialogInterface.OnClickListener listener){return options(labels,selected,listener,null,null);}
    ShopSheet setMultiChoiceItems(CharSequence[] labels,boolean[] checked,DialogInterface.OnMultiChoiceClickListener change){return options(labels,-1,null,checked,change);}
    private ShopSheet options(CharSequence[] labels,int selected,DialogInterface.OnClickListener listener,boolean[] checked,DialogInterface.OnMultiChoiceClickListener change){
        for(int i=0;i<labels.length;i++){
            final int index=i;
            LinearLayout line=new LinearLayout(ctx);line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(d(58));line.setPadding(d(14),d(12),d(12),d(12));
            TextView name=text(labels[i],16,INK,true);line.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            FrameLayout mark=new FrameLayout(ctx);line.addView(mark,lp(d(23),d(23)));
            Runnable paint=()->{
                boolean on=checked!=null?checked[index]:index==selected;
                name.setTextColor(on?GREEN:INK);line.setSelected(on);line.setActivated(on);
                line.setBackground(ripple(ctx,on?SOFT:Color.WHITE,15,on?GREEN:LINE));
                mark.removeAllViews();
                if(on||selected<0&&checked==null)mark.addView(new Icon(ctx,on?"check":"chevron",on?GREEN:MUTED));
                else mark.setBackground(shape(ctx,PAPER,checked==null?14:6,LINE));
                if(on)mark.setBackground(null);
            };
            paint.run();line.setFocusable(true);line.setOnClickListener(v->{
                if(checked!=null){checked[index]=!checked[index];paint.run();change.onClick(this,index,checked[index]);}
                else{dismiss();listener.onClick(this,index);}
            });
            LinearLayout.LayoutParams params=lp(-1,-2);params.bottomMargin=d(6);body.addView(line,params);rows.add(line);
        }return this;
    }
    private ShopSheet add(int kind,CharSequence s,DialogInterface.OnClickListener on){
        boolean main=kind==BUTTON_POSITIVE;
        TextView v=text(s,15,main?Color.WHITE:GREEN,true);v.setGravity(Gravity.CENTER);
        v.setMinHeight(d(50));v.setPadding(d(8),d(10),d(8),d(10));
        action(v,s.toString(),()->{dismiss();if(on!=null)on.onClick(this,kind);},main?GREEN:SOFT,25,0);
        buttons.put(kind,v);return this;
    }
    ShopSheet setPositiveButton(CharSequence s,DialogInterface.OnClickListener on){return add(BUTTON_POSITIVE,s,on);}
    ShopSheet setNegativeButton(CharSequence s,DialogInterface.OnClickListener on){return add(BUTTON_NEGATIVE,s,on);}
    ShopSheet setNeutralButton(CharSequence s,DialogInterface.OnClickListener on){return add(BUTTON_NEUTRAL,s,on);}
    ShopSheet setPositiveButton(int id,DialogInterface.OnClickListener on){return setPositiveButton(t("OK","موافق","OK"),on);}
    ShopSheet setNegativeButton(int id,DialogInterface.OnClickListener on){
        if(id==android.R.string.cancel&&on==null&&(!rows.isEmpty()||custom!=null))return this;
        return setNegativeButton(id==android.R.string.ok?t("Done","تم","Terminé"):t("Cancel","إلغاء","Annuler"),on);
    }

    TextView getButton(int type){return buttons.get(type);}
    @Override protected void onCreate(android.os.Bundle state){
        super.onCreate(state);
        android.content.res.Configuration config=ctx.getResources().getConfiguration();
        boolean compact=config.screenHeightDp<520||config.fontScale>1.4f;
        ScrollView outer=null;
        if(custom instanceof ScrollView)shell.addView(custom,compact?lp(-1,-2):new LinearLayout.LayoutParams(-1,-2,1));
        else{
            if(custom!=null)body.addView(custom);
            if(compact){scroll.removeView(body);shell.addView(body,lp(-1,-2));}
            else shell.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        }
        if(!buttons.isEmpty()){
            LinearLayout actions=new LinearLayout(ctx);actions.setGravity(Gravity.CENTER_VERTICAL);actions.setPadding(0,d(8),0,0);
            boolean stacked=config.fontScale>1.4f&&buttons.size()>1;
            if(stacked)actions.setOrientation(LinearLayout.VERTICAL);
            for(int id:new int[]{BUTTON_NEGATIVE,BUTTON_NEUTRAL,BUTTON_POSITIVE}){
                TextView button=buttons.get(id);if(button==null)continue;
                LinearLayout.LayoutParams cell=stacked?lp(-1,-2):new LinearLayout.LayoutParams(0,-2,id==BUTTON_POSITIVE?1.3f:1f);
                if(actions.getChildCount()>0){if(stacked)cell.topMargin=d(6);else cell.setMarginStart(d(6));}actions.addView(button,cell);
            }
            shell.addView(actions);
        }
        if(compact){
            outer=new ScrollView(ctx);outer.setVerticalScrollBarEnabled(false);
            outer.addView(shell,new ScrollView.LayoutParams(-1,-2));setContentView(outer);
        }else setContentView(shell);
        setCanceledOnTouchOutside(true);
        Window w=getWindow();if(w==null)return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setDimAmount(.42f);
        int width=ctx.getResources().getDisplayMetrics().widthPixels;
        boolean wide=width>=d(600);
        w.setLayout(Math.min(d(480),width-d(20)),-2);
        w.setGravity(wide?Gravity.CENTER:Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        WindowManager.LayoutParams params=w.getAttributes();params.y=wide?0:d(10);w.setAttributes(params);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        final ScrollView target=outer==null?scroll:outer;
        shell.post(()->{for(View row:rows)if(row.isSelected()){target.scrollTo(0,Math.max(0,row.getTop()+(compact?body.getTop():0)-d(60)));break;}});
        appear(shell);
    }
}
