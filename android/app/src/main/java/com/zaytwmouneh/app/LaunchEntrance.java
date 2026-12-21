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

/** From Olive to Gold: a connected two-second native cinematic entrance using photographic cutouts. */
final class LaunchEntrance extends View {
    static final long DURATION_MS = 2000;
    private static final int IVORY = 0xfffffcf5;
    private static final int BRANCH = 0, DROP = 1, RIPPLE = 3;
    private static final int TILE = 448;
    // Tip of the lower olive, in normalized coordinates of the actual branch sprite.
    // All branch transforms use this fixed attachment point, so the bead cannot drift off the fruit.
    private static final float OLIVE_TIP_X = .160f, OLIVE_TIP_Y = .194f;
    private static final float DROP_TIP_Y = -.483f;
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
        return ease(t, .89f, 1f);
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

    /** Zoom/rotate about the attached fruit instead of replacing it with a second image. */
    private void branchAtTip(Canvas c,float tipX,float tipY,float size,float angle,float alpha) {
        if(alpha<=0f || botanicalArt==null) return;
        int saved=c.save();
        c.translate(tipX,tipY);
        c.rotate(angle);
        c.translate(-OLIVE_TIP_X*size,-OLIVE_TIP_Y*size);
        float half=size*.5f;
        artBounds.set(-half,-half,half,half);
        artPaint.setAlpha(Math.min(255,Math.round(255*alpha)));
        c.drawBitmap(botanicalArt,SOURCE_RECTS[BRANCH],artBounds,artPaint);
        c.restoreToCount(saved);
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

        // The starting logo is identical to the Android starting window.
        if(botanicalArt==null) {
            seal(c,size,0f,fade);
            c.restoreToCount(saved);
            return;
        }
        // The branch uses its own safe camera scale, especially on short landscape screens.
        // The original logo's launch size stays unchanged.
        float scene=Math.min(size,Math.min(w*.40f,h*.30f));
        float opening=1f-ease(t,.075f,.21f);
        seal(c,size*mix(1f,.89f,1f-opening),0f,opening*fade);

        // Continuous shot: grow the very same branch, then push the camera toward its lower olive.
        // The attachment anchor travels with the fruit. There is no replacement olive or match-cut.
        float emerge=ease(t,.085f,.235f);
        float focus=ease(t,.225f,.465f);
        float pan=ease(t,.555f,.735f);
        float branchSize=scene*mix(.57f,1.31f,emerge)*mix(1f,1.43f,focus);
        float focusTipX=scene*mix(.19f,0f,focus);
        float focusTipY=scene*mix(.22f,-.38f,focus);
        float branchTipX=focusTipX;
        float branchTipY=focusTipY-scene*.64f*pan;
        float branchAngle=mix(-15f,0f,emerge)+mix(0f,3f,focus);
        float branchAlpha=emerge*(1f-ease(t,.60f,.745f));
        branchAtTip(c,branchTipX,branchTipY,branchSize,branchAngle,branchAlpha*fade);

        // The oil bead grows DOWN from the actual lower olive's skin.
        // Its top remains locked to the attachment point throughout growth and necking.
        float beadIn=ease(t,.365f,.415f);
        float beadGrow=ease(t,.365f,.525f);
        float neck=ease(t,.505f,.555f);
        float releaseRecovery=ease(t,.555f,.60f);
        float dropStretch=neck*(1f-releaseRecovery);
        float impact=ease(t,.693f,.73f);
        float sx=1f-.14f*dropStretch+.24f*impact;
        float sy=1f+.20f*dropStretch-.34f*impact;
        float beadSize=scene*mix(.045f,.34f,beadGrow);
        float freeGrow=1f+.16f*ease(t,.555f,.65f);
        float dropSize=beadSize*freeGrow;
        float release=.555f;
        float fall=Math.max(0f,Math.min(1f,(t-release)/(.713f-release)));
        // A gravity-like acceleration and a soft contact squash instead of a disappearing drop.
        float gravity=fall*fall;
        float dropX=t<release?branchTipX:0f;
        float attachCenter=branchTipY-DROP_TIP_Y*dropSize*sy;
        float releaseCenter=scene*(-.38f-DROP_TIP_Y*.34f*1.20f);
        float dropY=t<release?attachCenter:mix(releaseCenter,scene*.09f,gravity);
        float dropAlpha=beadIn*(1f-ease(t,.709f,.755f));
        sprite(c,DROP,dropX,dropY,dropSize,0f,dropAlpha*fade,sx,sy);

        // After contact, the same point expands into a thin, photographic liquid ring.
        // The camera levels from the falling drop to the original centered shop seal.
        float rippleIn=ease(t,.702f,.758f);
        float ringGrowth=ease(t,.705f,.857f);
        float ringOut=ease(t,.817f,.895f);
        float ringSize=mix(scene*.12f,size*1.08f,ringGrowth);
        float ringY=scene*mix(.25f,0f,ringGrowth);
        float echo=ease(t,.71f,.78f);
        float echoAlpha=rippleIn*(1f-ease(t,.77f,.825f))*.24f;
        if(echoAlpha>0f) {
            float er=scene*mix(.09f,.43f,echo);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(.75f,density*.75f));
            paint.setColor(0xffc4a15f);
            paint.setAlpha(Math.round(255*echoAlpha*fade));
            ring.set(-er,ringY-er*.74f,er,ringY+er*.74f);
            c.drawOval(ring,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        sprite(c,RIPPLE,0f,ringY,ringSize,mix(-16f,0f,ringGrowth),
                rippleIn*(1f-ringOut)*fade,1f,mix(.64f,1f,ringGrowth));

        // The ring resolves into the unchanged original logo before the home crossfade.
        float reveal=ease(t,.805f,.885f);
        seal(c,size*mix(.84f,1f,reveal),ringY*(1f-reveal),reveal*fade);
        c.restoreToCount(saved);
    }
}
