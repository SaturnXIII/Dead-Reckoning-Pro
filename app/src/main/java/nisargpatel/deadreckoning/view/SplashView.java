package nisargpatel.deadreckoning.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/**
 * What the app does, drawn behind its name: a track known by GPS (full line), then estimated step by
 * step (dashes) up to a position in its circle of uncertainty.
 */
public class SplashView extends View {

    public static final int DURATION_MS = 1700;
    private static final int WHITE = 0xFFFFFFFF, ACCENT = 0xFFFF5722, LIGHT = 0xFF64B5F6;
    /** Part of the track with GPS. */
    private static final float GPS_PART = 0.55f;

    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint back = new Paint();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint relief = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contours = new Path();
    private final Path part = new Path();
    private final PathMeasure track = new PathMeasure();
    private final float[] point = new float[2];
    private final ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
    private float progress;

    public SplashView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        relief.setStyle(Paint.Style.STROKE);
        relief.setStrokeWidth(dp);
        relief.setColor(ColorUtils.setAlphaComponent(WHITE, 20));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        animator.setDuration(DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator(1.3f));
        animator.addUpdateListener(a -> setProgress((float) a.getAnimatedValue()));
    }

    public void start() {
        animator.start();
    }

    /** 0..1 */
    public void setProgress(float value) {
        progress = value;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        back.setShader(new LinearGradient(0, 0, w * 0.6f, h, new int[]{0xFF1E88E5, 0xFF1565C0, 0xFF0A2F6B},
                new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP));
        glow.setShader(new RadialGradient(w / 2f, h * 0.36f, w * 0.75f,
                ColorUtils.setAlphaComponent(LIGHT, 90), 0x0064B5F6, Shader.TileMode.CLAMP));

        // Contour lines, as on a hiking map.
        contours.reset();
        for (int hill = 0; hill < 2; hill++) {
            float cx = hill == 0 ? w * 0.08f : w * 0.95f, cy = hill == 0 ? h * 0.16f : h * 0.66f;
            for (int ring = 1; ring <= 9; ring++) {
                float r = ring * 0.075f * w;
                for (int a = 0; a <= 360; a += 6) {
                    double t = Math.toRadians(a);
                    double bump = 1 + 0.16 * Math.sin(3 * t + hill) + 0.07 * Math.sin(5 * t + ring * 0.35);
                    float x = (float) (cx + Math.cos(t) * r * bump * 1.15), y = (float) (cy + Math.sin(t) * r * bump);
                    if (a == 0) contours.moveTo(x, y);
                    else contours.lineTo(x, y);
                }
                contours.close();
            }
        }

        Path route = new Path();
        route.moveTo(-0.05f * w, 0.93f * h);
        route.cubicTo(0.30f * w, 0.95f * h, 0.12f * w, 0.79f * h, 0.42f * w, 0.80f * h);
        route.cubicTo(0.72f * w, 0.81f * h, 0.62f * w, 0.91f * h, 0.80f * w, 0.86f * h);
        route.cubicTo(0.90f * w, 0.83f * h, 0.80f * w, 0.76f * h, 0.84f * w, 0.72f * h);
        track.setPath(route, false);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, back);
        canvas.drawRect(0, 0, w, h, glow);
        canvas.drawPath(contours, relief);

        float length = track.getLength(), end = length * progress, gps = length * GPS_PART;
        part.rewind();
        track.getSegment(0, Math.min(end, gps), part, true);
        line.setPathEffect(null);
        line.setColor(ColorUtils.setAlphaComponent(LIGHT, 70));
        line.setStrokeWidth(12 * dp);
        canvas.drawPath(part, line);
        line.setColor(WHITE);
        line.setStrokeWidth(4.5f * dp);
        canvas.drawPath(part, line);
        if (end > gps) {
            part.rewind();
            track.getSegment(gps, end, part, true);
            line.setColor(ACCENT);
            line.setPathEffect(new DashPathEffect(new float[]{1.5f * dp, 10 * dp}, 0));
            line.setStrokeWidth(6 * dp);
            canvas.drawPath(part, line);
            line.setPathEffect(null);
        }

        if (!track.getPosTan(end, point, null)) return;
        float estimated = Math.max(0, (progress - GPS_PART) / (1 - GPS_PART));
        float circle = (12 + 26 * estimated) * dp;
        fill.setColor(ColorUtils.setAlphaComponent(estimated > 0 ? ACCENT : LIGHT, 60));
        canvas.drawCircle(point[0], point[1], circle, fill);
        line.setColor(ColorUtils.setAlphaComponent(estimated > 0 ? ACCENT : LIGHT, 190));
        line.setStrokeWidth(1.5f * dp);
        canvas.drawCircle(point[0], point[1], circle, line);
        fill.setColor(WHITE);
        canvas.drawCircle(point[0], point[1], 9 * dp, fill);
        fill.setColor(0xFF1976D2);
        canvas.drawCircle(point[0], point[1], 6 * dp, fill);
    }
}
