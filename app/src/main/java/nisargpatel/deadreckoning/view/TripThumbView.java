package nisargpatel.deadreckoning.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import nisargpatel.deadreckoning.R;

/** The shape of a trip, north up, for lists. */
public class TripThumbView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private float[] outline = new float[0];

    public TripThumbView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.5f * dp);
    }

    /** See {@link nisargpatel.deadreckoning.model.Trip#getOutline()}. */
    public void setOutline(float[] outline) {
        this.outline = outline == null ? new float[0] : outline;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        paint.setColor(ContextCompat.getColor(getContext(), R.color.thumbBackground));
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 4 * dp, 4 * dp, paint);
        if (outline.length == 0) return;
        float west = outline[0], east = west, south = outline[1], north = south;
        for (int i = 3; i < outline.length; i += 3) {
            west = Math.min(west, outline[i]);
            east = Math.max(east, outline[i]);
            south = Math.min(south, outline[i + 1]);
            north = Math.max(north, outline[i + 1]);
        }
        float pad = 10 * dp;
        // A few metres of standing still must not fill the picture.
        float size = Math.max(20, Math.max((east - west) / (getWidth() - 2 * pad), (north - south) / (getHeight() - 2 * pad))
                * (getWidth() - 2 * pad));
        float scale = (getWidth() - 2 * pad) / size;
        float left = getWidth() / 2f - scale * (west + east) / 2, top = getHeight() / 2f + scale * (south + north) / 2;
        for (int i = 3; i < outline.length; i += 3) {
            paint.setColor(outline[i + 2] > 0 ? TrackLines.ESTIMATED : TrackLines.MEASURED);
            canvas.drawLine(left + scale * outline[i - 3], top - scale * outline[i - 2],
                    left + scale * outline[i], top - scale * outline[i + 1], paint);
        }
        int last = outline.length - 3;
        paint.setColor(outline[last + 2] > 0 ? TrackLines.ESTIMATED : TrackLines.MEASURED);
        canvas.drawCircle(left + scale * outline[last], top - scale * outline[last + 1], 3.5f * dp, paint);
    }
}
