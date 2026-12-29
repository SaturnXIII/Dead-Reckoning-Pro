package nisargpatel.deadreckoning.plan;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Draws the visible part of a plan at the right sharpness. Tiles are loaded in the background and
 * kept in one cache for all plans, so several large images can lie on top of each other.
 */
public final class PlanTiles {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(
            (int) Math.min(Runtime.getRuntime().maxMemory() / 1024 / 5, 128 * 1024)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final PlanStore store;
    private final Plan plan;
    private final Runnable onLoaded;
    private final Set<String> loading = new HashSet<>();
    private final Matrix toScreen = new Matrix();
    private final Matrix inverse = new Matrix();
    private final RectF visible = new RectF();
    private final RectF target = new RectF();
    private final Rect source = new Rect();
    private final Rect clip = new Rect();

    /** @param onLoaded called on the main thread when another tile can be drawn. */
    public PlanTiles(PlanStore store, Plan plan, Runnable onLoaded) {
        this.store = store;
        this.plan = plan;
        this.onLoaded = onLoaded;
    }

    /** @param planToScreen from plan pixels (as displayed) to the canvas. */
    public void draw(Canvas canvas, Matrix planToScreen, Paint paint) {
        // stored pixels -> displayed pixels (EXIF rotation) -> canvas
        toScreen.reset();
        toScreen.postRotate(plan.rotation);
        if (plan.rotation == 90) toScreen.postTranslate(plan.rawHeight, 0);
        else if (plan.rotation == 180) toScreen.postTranslate(plan.rawWidth, plan.rawHeight);
        else if (plan.rotation == 270) toScreen.postTranslate(0, plan.rawWidth);
        toScreen.postConcat(planToScreen);
        if (!toScreen.invert(inverse) || !canvas.getClipBounds(clip)) return;
        visible.set(clip);
        inverse.mapRect(visible);

        int level = 0;
        float scale = toScreen.mapRadius(1);
        while (level < plan.levels - 1 && scale * (2 << level) <= 1) level++;
        tile(plan.levels - 1, 0, 0); // the whole image in one tile, shown while the others load

        int span = PlanGeometry.TILE << level;
        int firstCol = Math.max(0, (int) Math.floor(visible.left / span));
        int firstRow = Math.max(0, (int) Math.floor(visible.top / span));
        int lastCol = Math.min((plan.rawWidth - 1) / span, (int) Math.floor(visible.right / span));
        int lastRow = Math.min((plan.rawHeight - 1) / span, (int) Math.floor(visible.bottom / span));
        canvas.save();
        canvas.concat(toScreen);
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = firstCol; col <= lastCol; col++) drawTile(canvas, paint, level, col, row);
        }
        canvas.restore();
    }

    private void drawTile(Canvas canvas, Paint paint, int level, int col, int row) {
        int span = PlanGeometry.TILE << level;
        target.set(col * span, row * span, Math.min(plan.rawWidth, (col + 1) * span),
                Math.min(plan.rawHeight, (row + 1) * span));
        Bitmap b = tile(level, col, row);
        if (b != null) {
            canvas.drawBitmap(b, null, target, paint);
            return;
        }
        // Not loaded yet: the same area from a coarser tile. One layer only, or transparency would add up.
        for (int up = 1; level + up < plan.levels; up++) {
            Bitmap coarse = CACHE.get(key(level + up, col >> up, row >> up));
            if (coarse == null) continue;
            int sample = 1 << (level + up);
            int left = (col >> up) * PlanGeometry.TILE, top = (row >> up) * PlanGeometry.TILE;
            source.set((int) (target.left / sample) - left, (int) (target.top / sample) - top,
                    Math.min(coarse.getWidth(), (int) Math.ceil(target.right / sample) - left),
                    Math.min(coarse.getHeight(), (int) Math.ceil(target.bottom / sample) - top));
            canvas.drawBitmap(coarse, source, target, paint);
            return;
        }
    }

    private String key(int level, int col, int row) {
        return plan.id + "/" + level + "_" + col + "_" + row;
    }

    private Bitmap tile(int level, int col, int row) {
        String key = key(level, col, row);
        Bitmap b = CACHE.get(key);
        if (b != null || !loading.add(key)) return b;
        String path = store.tileFile(plan.id, level, col, row).getPath();
        LOADER.execute(() -> {
            Bitmap loaded = BitmapFactory.decodeFile(path);
            MAIN.post(() -> {
                if (loaded == null) return; // stays marked, so it is not retried on every frame
                CACHE.put(key, loaded);
                loading.remove(key);
                onLoaded.run();
            });
        });
        return null;
    }
}
