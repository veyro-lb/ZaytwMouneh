package com.zaytwmouneh.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

/** From Olive to Gold: a one-shot native cinematic entrance using four local photographic cutouts. */
final class LaunchEntrance extends View {
    static final long DURATION_MS = 1500;
    private static final int IVORY = 0xfffffcf5;
    private static final int BRANCH = 0, DROP = 1, OLIVE = 2, RIPPLE = 3;
    private static final int TILE = 320;
    private static final Rect[] SOURCE_RECTS = {
            new Rect(0,0,TILE,TILE), new Rect(TILE,0,2*TILE,TILE),
            new Rect(0,TILE,TILE,2*TILE), new Rect(TILE,TILE,2*TILE,2*TILE)
    };
    private final FrameLayout host;
    private final View content;
    private final Drawable logo;
    private final int previousAccessibility;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Bitmap botanicalArt;
    private final RectF artBounds = new RectF();
    private final RectF ring = new RectF();
    private final float density;
    private long start = -1;
    private boolean finished;
    private final Runnable deadline = this::finish;

    static boolean eligible(Context context, Intent intent, boolean restoring) {
        if (restoring || intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
                || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                || intent.hasExtra("pantry_list") || intent.hasExtra("notification_route")) return false;
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return false;
        if (Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f
                || Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) <= 0f) return false;
        AccessibilityManager accessibility = (AccessibilityManager)
                context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return accessibility == null || !accessibility.isTouchExplorationEnabled();
    }

    static LaunchEntrance attach(FrameLayout host, View content) {
        Drawable mark;
        try {
            mark = host.getContext().getDrawable(R.drawable.zwm_launch_logo);
        } catch (android.content.res.Resources.NotFoundException missing) {
            return null; // A missing launch asset must never delay shop access.
        }
        if (mark == null) return null;
        LaunchEntrance view = new LaunchEntrance(host, content, mark.mutate());
        host.addView(view, new FrameLayout.LayoutParams(-1, -1));
        content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // Bound the overlay even if the first frame is stalled.
        view.postDelayed(view.deadline, DURATION_MS + 250);
        return view;
    }

    private static Bitmap loadBotanicalArt(Context context) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            return BitmapFactory.decodeResource(context.getResources(), R.drawable.zwm_motion_botanicals, options);
        } catch (android.content.res.Resources.NotFoundException missing) {
            return null; // The original logo remains the offline fallback.
        }
    }

    LaunchEntrance(FrameLayout host, View content, Drawable logo) {
        this(host, content, logo, loadBotanicalArt(host.getContext()));
    }

    LaunchEntrance(FrameLayout host, View content, Drawable logo, Bitmap atlas) {
        super(host.getContext());
        botanicalArt = atlas != null && atlas.getWidth() == 2*TILE && atlas.getHeight() == 2*TILE ? atlas : null;
        this.host = host;
        this.content = content;
        this.logo = logo;
        this.previousAccessibility = content.getImportantForAccessibility();
        this.density = getResources().getDisplayMetrics().density;
        setElevation(100 * density);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(true);
        setOnClickListener(v -> finish());
    }

    void finish() {
        if (finished) return;
        finished = true;
        removeCallbacks(deadline);
        if (content.getParent() == host)
            content.setImportantForAccessibility(previousAccessibility);
        if (getParent() == host) host.removeView(this);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(deadline);
        if (!finished) {
            finished = true;
            if (content.getParent() == host)
                content.setImportantForAccessibility(previousAccessibility);
        }
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (finished) return;
        long now = SystemClock.uptimeMillis();
        if (start < 0) start = now;
        float t = Math.min(1f, (now - start) / (float)DURATION_MS);
        drawMotion(canvas, t);
        if (t >= 1f) post(deadline);
        else postInvalidateOnAnimation();
    }

    private static float smooth(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x*x*(3f - 2f*x);
    }

    private static float ease(float t, float from, float to) {
        return smooth((t - from) / (to - from));
    }

    static float homeReveal(float t) {
        return ease(t, .86f, 1f);
    }

    private static float mix(float a, float b, float u) {
        return a + (b-a)*u;
    }

    private void sprite(Canvas c, int index, float x, float y, float size,
                        float angle, float alpha, float sx, float sy) {
        if (alpha <= 0f || size <= 0f || botanicalArt == null) return;
        int save=c.save();
        c.translate(x,y);
        c.rotate(angle);
        c.scale(sx,sy);
        float half=size*.5f;
        artBounds.set(-half,-half,half,half);
        artPaint.setAlpha(Math.min(255,Math.round(255*alpha)));
        c.drawBitmap(botanicalArt,SOURCE_RECTS[index],artBounds,artPaint);
        c.restoreToCount(save);
    }

    private void seal(Canvas c,float size,float y,float alpha) {
        if(alpha<=0f || size<=0f) return;
        float half=size*.5f;
        logo.setBounds(Math.round(-half),Math.round(y-half),Math.round(half),Math.round(y+half));
        logo.setAlpha(Math.min(255,Math.round(255*alpha)));
        logo.draw(c);
    }

    // The full sequence is device-independent and never waits on images or a network.
    // Package-visible for deterministically rendering actual animation frames in tests.
    void drawMotion(Canvas c, float t) {
        t=Math.max(0f,Math.min(1f,t));
        final float fade=1f-homeReveal(t);
        if(fade<=0f) return;
        c.drawColor(Color.argb(Math.round(255*fade),Color.red(IVORY),Color.green(IVORY),Color.blue(IVORY)));
        float w=getWidth(), h=getHeight();
        // Keep the launch mark at its original size and leave room for the branch and falling oil.
        float size=Math.min(180*density,Math.min(w,h)*.50f);
        if(size<=0f) return;
        int saved=c.save();
        c.translate(w*.5f,h*.5f);

        // The system launch window and this first frame share the exact same original seal.
        if(botanicalArt==null) {
            seal(c,size,0f,fade);
            c.restoreToCount(saved);
            return;
        }
        float opening=1f-ease(t,.10f,.26f);
        seal(c,size*mix(1f,.84f,1f-opening),0f,opening*fade);

        // A real olive branch unfolds from the seal with a gentle stem-led rotation.
        float emerge=ease(t,.11f,.29f);
        float branchExit=ease(t,.36f,.54f);
        float branchAlpha=emerge*(1f-branchExit);
        float branchSize=size*mix(.58f,1.18f,emerge)*mix(1f,.92f,branchExit);
        sprite(c,BRANCH,size*mix(-.10f,-.06f,emerge)-size*.24f*branchExit,
                size*mix(.10f,-.22f,emerge)-size*.20f*branchExit,branchSize,
                mix(-18f,1f,emerge)-10f*branchExit,branchAlpha*fade,1f,1f);

        // Move from the branch to a single olive. Its little bead becomes the larger drop.
        float oliveIn=ease(t,.25f,.39f);
        float oliveFocus=ease(t,.35f,.50f);
        float oliveOut=ease(t,.47f,.58f);
        float oliveX=size*mix(.36f,0f,oliveFocus);
        float oliveY=size*mix(.49f,-.46f,oliveFocus);
        sprite(c,OLIVE,oliveX,oliveY,size*mix(.30f,.57f,oliveFocus),
                mix(12f,-6f,oliveFocus),oliveIn*(1f-oliveOut)*fade,1f,1f);

        // A cinematic close-up of the golden liquid accelerates gently and compresses on landing.
        float dropIn=ease(t,.46f,.53f);
        float fall=Math.max(0f,Math.min(1f,(t-.46f)/.19f));
        float fallCurve=fall*fall*(3f-2f*fall);
        float dropOut=ease(t,.62f,.69f);
        float impact=ease(t,.60f,.65f);
        float dropSize=size*mix(.14f,.49f,ease(t,.47f,.58f));
        float dropX=size*mix(.10f,0f,fallCurve);
        float dropY=size*mix(-.22f,.12f,fallCurve);
        sprite(c,DROP,dropX,dropY,dropSize,mix(7f,0f,fallCurve),
                dropIn*(1f-dropOut)*fade,1f+.23f*impact,1f-.32f*impact);

        // The oil ring expands from the point of contact, gently levels out and becomes the seal.
        float rippleIn=ease(t,.60f,.72f);
        float ringGrowth=ease(t,.60f,.79f);
        float ringOut=ease(t,.78f,.86f);
        float ringSize=size*mix(.13f,1.13f,ringGrowth);
        float ringY=size*mix(.27f,0f,ringGrowth);
        // A restrained, fine echo of the impact fades before the main ring completes.
        float echo=ease(t,.61f,.70f);
        float echoAlpha=rippleIn*(1f-ease(t,.70f,.78f))*.30f;
        if(echoAlpha>0f) {
            float er=size*mix(.10f,.43f,echo);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(.75f,density*.75f));
            paint.setColor(0xffc4a15f);
            paint.setAlpha(Math.round(255*echoAlpha*fade));
            ring.set(-er,ringY-er*.76f,er,ringY+er*.76f);
            c.drawOval(ring,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        sprite(c,RIPPLE,0f,ringY,ringSize,mix(-30f,0f,ringGrowth),
                rippleIn*(1f-ringOut)*fade,1f,mix(.64f,1f,ringGrowth));

        // The generated liquid circle is replaced by the unchanged original shop mark.
        float reveal=ease(t,.72f,.83f);
        seal(c,size*mix(.83f,1f,reveal),ringY*(1f-reveal),reveal*fade);
        c.restoreToCount(saved);
    }
}
