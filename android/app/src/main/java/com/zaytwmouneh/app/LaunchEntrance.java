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
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

/** A one-shot olive-leaf motion signature using a tiny local botanical sprite atlas. */
final class LaunchEntrance extends View {
    static final long DURATION_MS = 1080;
    private static final int IVORY = 0xfffffcf5;
    private static final int[] COLORS = {0xff456a43, 0xff78936b, 0xff68752d, 0xff264f36, 0xff9da98a, 0xff392832};
    private static final int[] SPRITES = {0, 1, 2, 0, 1, 3};
    private static final float[] ANGLES = {-.12f,.09f,-.10f,.12f,.06f,-.07f};
    private static final int TILE = 160;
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
    private final Path leafShape = new Path();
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
            return null; // The original vector leaves are a safe offline fallback.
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
        // Small vector fallback, used only if the optional botanical atlas cannot be decoded.
        leafShape.moveTo(0f, -1f);
        leafShape.cubicTo(.67f, -.50f, .69f, .37f, 0f, 1f);
        leafShape.cubicTo(-.69f, .37f, -.67f, -.50f, 0f, -1f);
        leafShape.close();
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

    // Frame geometry is independent of device width, orientation, font scale, or locale.
    // Package-visible so regression tests can render exact frames without a real clock.
    void drawMotion(Canvas c, float t) {
        t = Math.max(0f, Math.min(1f, t));
        final float fade = 1f - smooth((t - .76f) / .24f);
        if (fade <= 0f) return;
        c.drawColor(Color.argb(Math.round(255*fade), Color.red(IVORY), Color.green(IVORY), Color.blue(IVORY)));
        float width = getWidth(), height = getHeight();
        float cx = width/2f, cy = height/2f;
        float shortSide = Math.min(width, height);
        // Match the system starting-window mark size when space allows; leave room for motion.
        float size = Math.min(180*density, shortSide*.53f);
        float radius = size*.57f;
        float bloom = smooth(t/.25f);
        float converge = smooth((t-.29f)/.40f);
        float leafAlpha = smooth(t/.13f) * (1f-smooth((t-.54f)/.16f)) * fade;
        float seal = (1f - .91f*bloom) + .91f*bloom*converge;
        float sealScale = 1f - .18f*bloom + .18f*bloom*converge;

        int save = c.save();
        c.translate(cx, cy);
        // The light golden trace echoes the circle in the actual logo.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density*1.15f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0xffc5a36a);
        paint.setAlpha(Math.round(110*leafAlpha));
        float trace = radius*(.84f+.08f*bloom);
        ring.set(-trace,-trace,trace,trace);
        c.drawArc(ring,-112f+62f*converge,220f*leafAlpha,false,paint);
        paint.setStyle(Paint.Style.FILL);

        // Each leaf floats on a different gentle curved path, then folds into the seal.
        for (int i=0;i<COLORS.length;i++) {
            double angle = -Math.PI/2 + i*Math.PI/3 + ANGLES[i] + .48f*bloom - .90f*converge;
            float travel = radius*(.33f+.88f*bloom)*(1f-.87f*converge);
            float x = (float)Math.cos(angle)*travel;
            float y = (float)Math.sin(angle)*travel + (float)Math.sin(t*Math.PI*2+i)*size*.025f;
            boolean fruit = SPRITES[i] >= 2;
            float scale = size*(fruit ? .147f : .181f + (i%2)*.010f)*(1f-.42f*converge);
            int leafSave = c.save();
            c.translate(x,y);
            c.rotate((float)Math.toDegrees(angle)+(fruit ? 38f : 15f)
                    + 38f*converge + (float)Math.sin(t*Math.PI*2+i)*12f);
            if (botanicalArt != null) {
                // Real cutouts keep their native texture, vein detail, highlights and transparent edges.
                // A slight turn changes each leaf's apparent width as it floats.
                float widthFactor = fruit ? 1f : .86f+.14f*(float)Math.cos(t*Math.PI*2+i);
                artBounds.set(-scale*widthFactor,-scale,scale*widthFactor,scale);
                artPaint.setAlpha(Math.round(255*leafAlpha));
                c.drawBitmap(botanicalArt, SOURCE_RECTS[SPRITES[i]], artBounds, artPaint);
                c.restoreToCount(leafSave);
                continue;
            }
            c.scale(scale*.75f,scale*.75f);
            paint.setColor(COLORS[i]);
            paint.setAlpha(Math.round(250*leafAlpha));
            if (fruit) {
                c.drawOval(-.55f,-.83f,.55f,.83f,paint);
                paint.setColor(0xfff3dfae);
                paint.setAlpha(Math.round(100*leafAlpha));
                c.drawOval(-.20f,-.51f,.01f,-.24f,paint);
            } else {
                c.drawPath(leafShape,paint);
                paint.setStrokeWidth(.045f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(0xffe0e8d5);
                paint.setAlpha(Math.round(120*leafAlpha));
                c.drawLine(0f,-.70f,0f,.65f,paint);
            }
            c.restoreToCount(leafSave);
        }
        float half = size*.5f*sealScale*(1f-.06f*smooth((t-.76f)/.24f));
        logo.setBounds(Math.round(-half),Math.round(-half),Math.round(half),Math.round(half));
        logo.setAlpha(Math.round(255*seal*fade));
        logo.draw(c);
        c.restoreToCount(save);
    }
}
