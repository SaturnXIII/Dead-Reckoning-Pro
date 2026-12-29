package nisargpatel.deadreckoning.plan;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Pan and zoom over a tiled plan. Only the visible tiles are kept in memory. */
public class PlanView extends View {

    public interface OnTap {
        void onTap(double x, double y);
    }

    private final float dp = getResources().getDisplayMetrics().density;
    private final Matrix view = new Matrix();   // plan pixels -> screen
    private final Matrix inverse = new Matrix();
    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PlanTiles tiles;
    private Plan plan;
    private OnTap onTap;
    private boolean fitted;

    // Overlays, in plan pixels
    private final List<double[]> measure = new ArrayList<>();
    private String measureLabel;
    private List<double[]> anchors = new ArrayList<>();
    private double[] position;
    private double positionRadius;
    private List<double[]> track = new ArrayList<>();

    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;

    public PlanView(Context context) {
        super(context);
        setBackgroundColor(Color.DKGRAY);
        scaler = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                view.postTranslate(-dx, -dy);
                invalidate();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (plan == null || onTap == null || !view.invert(inverse)) return false;
                float[] p = {e.getX(), e.getY()};
                inverse.mapPoints(p);
                if (p[0] >= 0 && p[1] >= 0 && p[0] <= plan.width() && p[1] <= plan.height()) {
                    performClick();
                    onTap.onTap(p[0], p[1]);
                }
                return true;
            }
        });
    }

    public void setPlan(PlanStore store, Plan plan) {
        this.plan = plan;
        tiles = new PlanTiles(store, plan, this::invalidate);
        fitted = false;
        invalidate();
    }

    public void setOnTap(OnTap listener) {
        onTap = listener;
    }

    public void setMeasure(List<double[]> points, String label) {
        measure.clear();
        measure.addAll(points);
        measureLabel = label;
        invalidate();
    }

    public void setLocation(List<double[]> anchors, double[] position, double radiusPixels, List<double[]> track) {
        this.anchors = anchors;
        this.position = position;
        this.positionRadius = radiusPixels;
        this.track = track;
        invalidate();
    }

    private float scale() {
        float[] v = new float[9];
        view.getValues(v);
        return v[Matrix.MSCALE_X];
    }

    private void zoom(float factor, float x, float y) {
        float current = scale();
        float fit = fitScale();
        float target = Math.max(fit / 2, Math.min(8 * dp, current * factor));
        view.postScale(target / current, target / current, x, y);
        invalidate();
    }

    private float fitScale() {
        return Math.min(getWidth() / (float) plan.width(), getHeight() / (float) plan.height());
    }

    private void fit() {
        float s = fitScale();
        view.reset();
        view.postScale(s, s);
        view.postTranslate((getWidth() - plan.width() * s) / 2, (getHeight() - plan.height() * s) / 2);
        fitted = true;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (plan == null) return false;
        scaler.onTouchEvent(e);
        if (!scaler.isInProgress()) gestures.onTouchEvent(e);
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (plan == null || getWidth() == 0) return;
        if (!fitted) fit();
        tiles.draw(canvas, view, tilePaint);
        drawOverlays(canvas);
    }

    private float[] screen(double[] p) {
        float[] out = {(float) p[0], (float) p[1]};
        view.mapPoints(out);
        return out;
    }

    private void drawOverlays(Canvas canvas) {
        if (track.size() > 1) {
            Path path = new Path();
            for (int i = 0; i < track.size(); i++) {
                float[] p = screen(track.get(i));
                if (i == 0) path.moveTo(p[0], p[1]);
                else path.lineTo(p[0], p[1]);
            }
            stroke(Color.parseColor("#F44336"), 4 * dp);
            canvas.drawPath(path, paint);
        }
        for (double[] a : anchors) dot(canvas, a, Color.parseColor("#4CAF50"));
        if (position != null) {
            float[] p = screen(position);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(50, 25, 118, 210));
            canvas.drawCircle(p[0], p[1], (float) positionRadius * scale(), paint);
            dot(canvas, position, Color.parseColor("#1976D2"));
        }
        for (double[] m : measure) dot(canvas, m, Color.parseColor("#FF9800"));
        if (measure.size() == 2) {
            float[] a = screen(measure.get(0));
            float[] b = screen(measure.get(1));
            stroke(Color.parseColor("#FF9800"), 3 * dp);
            canvas.drawLine(a[0], a[1], b[0], b[1], paint);
            if (measureLabel != null) label(canvas, measureLabel, (a[0] + b[0]) / 2, (a[1] + b[1]) / 2 - 10 * dp);
        }
        drawScaleBar(canvas);
    }

    private void drawScaleBar(Canvas canvas) {
        if (!plan.hasScale()) return;
        double metresPerScreenPixel = plan.metersPerPixel / scale();
        double target = 100 * dp * metresPerScreenPixel;
        double pow = Math.pow(10, Math.floor(Math.log10(target)));
        double nice = target / pow >= 5 ? 5 * pow : target / pow >= 2 ? 2 * pow : pow;
        float length = (float) (nice / metresPerScreenPixel);
        float x = 16 * dp, y = getHeight() - 20 * dp;
        stroke(Color.BLACK, 6 * dp);
        canvas.drawLine(x, y, x + length, y, paint);
        stroke(Color.WHITE, 3 * dp);
        canvas.drawLine(x, y, x + length, y, paint);
        String text = nice >= 1 ? Math.round(nice) + " m" : nice + " m";
        label(canvas, text, x + length / 2, y - 10 * dp);
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        paint.setStrokeWidth(width);
    }

    private void dot(Canvas canvas, double[] at, int color) {
        float[] p = screen(at);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(p[0], p[1], 9 * dp, paint);
        paint.setColor(color);
        canvas.drawCircle(p[0], p[1], 6 * dp, paint);
    }

    private void label(Canvas canvas, String text, float x, float y) {
        paint.setTextSize(14 * dp);
        paint.setTextAlign(Paint.Align.CENTER);
        stroke(Color.BLACK, 3 * dp);
        canvas.drawText(text, x, y, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawText(text, x, y, paint);
    }
}
