package com.zaytwmouneh.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
    private static final float OLIVE_TIP_X = .176f, OLIVE_TIP_Y = .188f;
    private static final float DROP_TIP_Y = -.474f;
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
    private final BranchMesh branchMesh;
    private final Path oilNeck = new Path();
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
        branchMesh = botanicalArt == null ? null : new BranchMesh(Bitmap.createBitmap(botanicalArt,0,0,TILE,TILE));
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

    /** Deform the branch texture at each frame. The stem is rooted, leaves have independent
     * curvature, and the fruit's localized weight bends the twig rather than rotating a flat photo. */
    private static final class BranchMesh {
        private static final int STEPS=26;
        private static final int COUNT=(STEPS+1)*(STEPS+1);
        // Leaf tips and deformation directions, mapped to the photographic branch tile.
        private static final float[][] LEAVES={
                {.24f,.43f,.95f,.22f,.15f},
                {.43f,.17f,1f,.12f,.19f},
                {.75f,.07f,.79f,.61f,.19f},
                {.95f,.04f,.80f,.55f,.14f},
                {.96f,.26f,.18f,1f,.16f},
                {.67f,.79f,-.55f,.83f,.15f},
                {.64f,.86f,-.20f,.98f,.17f},
                {.36f,.54f,.55f,-.83f,.11f}
        };
        final Bitmap image;
        final float[] baseX=new float[COUNT],baseY=new float[COUNT];
        final float[] stemWeight=new float[COUNT],fruitWeight=new float[COUNT];
        final float[][] weights=new float[LEAVES.length][COUNT];
        final float[] motion=new float[LEAVES.length],vertices=new float[COUNT*2];
        float tipX,tipY;
        BranchMesh(Bitmap image) {
            this.image=image;
            int i=0;
            for(int y=0;y<=STEPS;y++) for(int x=0;x<=STEPS;x++,i++) {
                float u=x/(float)STEPS,v=y/(float)STEPS;
                baseX[i]=u;baseY[i]=v;
                // Deflection increases quadratically away from the rooted lower-left end.
                float along=Math.max(0f,Math.min(1f,((u-.095f)+(.95f-v))*.60f));
                stemWeight[i]=along*along;
                float fx=u-.65f,fy=v-.61f;
                fruitWeight[i]=(float)Math.exp(-(fx*fx+fy*fy)/.020f);
                for(int k=0;k<LEAVES.length;k++) {
                    float[] l=LEAVES[k];float dx=u-l[0],dy=v-l[1];
                    float radius=l[4];
                    weights[k][i]=(float)Math.exp(-(dx*dx+dy*dy)/(radius*radius));
                }
            }
        }
        void pose(float t,float load,float recoil) {
            float entry=Math.max(0f,(t-.085f)/.35f);
            float spring=(float)(.055*Math.exp(-2.9*entry)*Math.sin(8.5*entry-.75));
            float breeze=(float)(.023*Math.sin(t*2*Math.PI*1.65+.33));
            float flex=spring+breeze+.035f*load-.056f*recoil;
            for(int k=0;k<motion.length;k++) {
                // Different phase, stiffness and direction: the leaves never sway in lockstep.
                float phase=.91f*k;
                motion[k]=(float)(.026*Math.sin(t*2*Math.PI*(2.6+.12*k)+phase)
                        +.008*Math.sin(t*2*Math.PI*5.1+phase*.67)+.012*recoil*Math.cos(phase));
                motion[k]*=ease(t,.09f,.25f);
            }
            for(int i=0;i<COUNT;i++) {
                float u=baseX[i]+stemWeight[i]*flex*.58f;
                float v=baseY[i]+stemWeight[i]*flex*.90f+
                        fruitWeight[i]*(.018f*load-.024f*recoil);
                for(int k=0;k<motion.length;k++) {
                    float shift=weights[k][i]*motion[k];
                    u+=shift*LEAVES[k][2];v+=shift*LEAVES[k][3];
                }
                vertices[i*2]=u;vertices[i*2+1]=v;
            }
            // Locate the fruit's actual deformed point in the same mesh to keep the oil neck attached.
            float u=(.5f+OLIVE_TIP_X)*STEPS,v=(.5f+OLIVE_TIP_Y)*STEPS;
            int ix=Math.min(STEPS-1,(int)u),iy=Math.min(STEPS-1,(int)v);
            float fx=u-ix,fy=v-iy;
            int a=(iy*(STEPS+1)+ix)*2,b=a+2,d=a+(STEPS+1)*2,e=d+2;
            tipX=mix(mix(vertices[a],vertices[b],fx),mix(vertices[d],vertices[e],fx),fy);
            tipY=mix(mix(vertices[a+1],vertices[b+1],fx),mix(vertices[d+1],vertices[e+1],fx),fy);
        }
        void draw(Canvas c,Paint paint,float x,float y,float size,float angle,float alpha) {
            int saved=c.save();
            c.translate(x,y);c.rotate(angle);c.scale(size,size);
            c.translate(-tipX,-tipY);
            paint.setAlpha(Math.min(255,Math.round(255*alpha)));
            c.drawBitmapMesh(image,STEPS,STEPS,vertices,0,null,0,paint);
            c.restoreToCount(saved);
        }
    }

    /** A thin curved bridge of oil, tapered as surface tension gives way. */
    private void drawOilNeck(Canvas c,float x,float y,float bottom,float width,float alpha) {
        if(alpha<=0f || bottom<=y || width<=0f)return;
        float middle=mix(y,bottom,.55f);
        oilNeck.rewind();
        oilNeck.moveTo(x-width,y);
        oilNeck.cubicTo(x-width*.75f,middle,x-width*.18f,middle,x-width*.35f,bottom);
        oilNeck.lineTo(x+width*.35f,bottom);
        oilNeck.cubicTo(x+width*.18f,middle,x+width*.75f,middle,x+width,y);
        oilNeck.close();
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xffb88421);
        paint.setAlpha(Math.round(255*alpha));
        c.drawPath(oilNeck,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(.4f,width*.40f));
        paint.setColor(0xfff6dd8c);paint.setAlpha(Math.round(190*alpha));
        c.drawLine(x-width*.20f,y+width*.20f,x,bottom,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static float tipSway(float t) {
        return (float)(.013*Math.sin(t*2*Math.PI*2.1+.4))*ease(t,.09f,.25f);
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

        // One photographic branch with an elastic twig, independent leaf flex and fruit weight.
        float emerge=ease(t,.085f,.235f);
        float focus=ease(t,.225f,.465f);
        float pan=ease(t,.555f,.735f);
        float branchSize=scene*mix(.57f,1.31f,emerge)*mix(1f,1.43f,focus);
        float beadIn=ease(t,.365f,.415f);
        float beadGrow=ease(t,.365f,.525f);
        final float release=.555f;
        float neck=ease(t,.505f,release);
        float load=beadGrow*(1f-ease(t,release,.590f));
        float afterRelease=Math.max(0f,t-release);
        float recoil=t<release?0f:(float)(Math.exp(-13f*afterRelease)*Math.sin(2*Math.PI*5.8*afterRelease));
        float branchTipX=scene*(mix(.19f,0f,focus)+tipSway(t));
        float branchTipY=scene*(mix(.22f,-.38f,focus)+.024f*load-.038f*recoil-.64f*pan);
        float branchAngle=mix(-15f,0f,emerge)+mix(0f,3f,focus)+2.2f*recoil;
        float branchAlpha=emerge*(1f-ease(t,.60f,.745f));
        branchMesh.pose(t,load,recoil);
        if(branchAlpha>0f)
            branchMesh.draw(c,artPaint,branchTipX,branchTipY,branchSize,branchAngle,branchAlpha*fade);

        // Surface tension: an oil bead grows directly out of the fruit's moving mesh anchor.
        // The connecting neck tapers, stretches and finally snaps; the twig springs back.
        float releaseRecovery=ease(t,release,.60f);
        float dropStretch=neck*(1f-releaseRecovery);
        float impact=ease(t,.693f,.73f);
        float sx=1f-.14f*dropStretch+.24f*impact;
        float sy=1f+.20f*dropStretch-.34f*impact;
        float beadSize=scene*mix(.045f,.34f,beadGrow);
        float freeGrow=1f+.16f*ease(t,release,.65f);
        float dropSize=beadSize*freeGrow;
        float neckLength=scene*(.005f+.050f*neck);
        float fall=Math.max(0f,Math.min(1f,(t-release)/(.713f-release)));
        float gravity=fall*fall;
        float releaseX=scene*tipSway(release);
        float dropX=t<release?branchTipX:mix(releaseX,0f,gravity);
        float attachCenter=branchTipY+neckLength-DROP_TIP_Y*dropSize*sy;
        float releaseCenter=scene*(-.38f+.024f+.055f-DROP_TIP_Y*.34f*1.20f);
        float dropY=t<release?attachCenter:mix(releaseCenter,scene*.09f,gravity);
        float dropAlpha=beadIn*(1f-ease(t,.709f,.755f));
        if(t<release && beadIn>0f) {
            // A short overlap into the fruit skin and the photoreal droplet eliminates any visible gap.
            float top=attachCenter+DROP_TIP_Y*dropSize*sy;
            drawOilNeck(c,branchTipX,branchTipY-scene*.010f,top+scene*.012f,
                    scene*mix(.010f,.0045f,neck),beadIn*fade);
        } else if(t>=release && t<.60f) {
            // The tiny residual meniscus retracts immediately as the larger droplet separates.
            float residue=1f-ease(t,release,.60f);
            drawOilNeck(c,branchTipX,branchTipY-scene*.006f,
                    branchTipY+scene*.023f*residue,scene*.005f*residue,residue*branchAlpha*fade);
        }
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
