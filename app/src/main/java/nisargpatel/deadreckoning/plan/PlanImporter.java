package nisargpatel.deadreckoning.plan;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;

import nisargpatel.deadreckoning.map.MapSources;

/**
 * Cuts an image of any size into a pyramid of small tiles, decoding one strip at a time so memory
 * stays bounded. Run it off the main thread.
 */
public final class PlanImporter {

    private static final int STRIP_TILES = 8;

    public interface Progress {
        void onProgress(int percent);
    }

    private PlanImporter() {}

    public static Plan importImage(Context context, Uri uri, Progress progress) throws IOException {
        PlanStore store = new PlanStore(context);
        Plan plan = new Plan();
        plan.id = UUID.randomUUID().toString();
        plan.name = displayName(context, uri);
        File dir = store.dir(plan.id);
        if (!dir.mkdirs()) throw new IOException("Cannot create " + dir);
        boolean done = false;
        try {
            File source = new File(dir, "source");
            MapSources.copy(context, uri, source);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(source.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Not a readable image");
            plan.rawWidth = bounds.outWidth;
            plan.rawHeight = bounds.outHeight;
            plan.rotation = rotation(source);
            plan.levels = PlanGeometry.levels(plan.rawWidth, plan.rawHeight);
            tile(store, plan, source, progress);
            source.delete();
            store.save(plan);
            done = true;
            return plan;
        } catch (OutOfMemoryError e) {
            throw new IOException("Not enough memory for this image");
        } finally {
            if (!done) store.delete(plan.id);
        }
    }

    @SuppressWarnings("deprecation") // the replacement needs API 31
    private static void tile(PlanStore store, Plan plan, File source, Progress progress) throws IOException {
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(source.getPath(), false);
        if (decoder == null) throw new IOException("Unsupported image format (use JPEG, PNG or WebP)");
        try {
            long total = 0, done = 0;
            for (int level = 0; level < plan.levels; level++) {
                int span = PlanGeometry.TILE << level;
                total += (long) ceil(plan.rawWidth, span) * ceil(plan.rawHeight, span);
            }
            for (int level = 0; level < plan.levels; level++) {
                int span = PlanGeometry.TILE << level;
                int cols = ceil(plan.rawWidth, span);
                int rows = ceil(plan.rawHeight, span);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1 << level;
                for (int row = 0; row < rows; row++) {
                    for (int first = 0; first < cols; first += STRIP_TILES) {
                        if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
                        Rect area = new Rect(first * span, row * span,
                                Math.min(plan.rawWidth, (first + STRIP_TILES) * span),
                                Math.min(plan.rawHeight, (row + 1) * span));
                        Bitmap strip = decoder.decodeRegion(area, options);
                        if (strip == null) throw new IOException("Cannot decode the image");
                        for (int c = 0; c < STRIP_TILES && first + c < cols; c++) {
                            writeTile(strip, c * PlanGeometry.TILE, store.tileFile(plan.id, level, first + c, row));
                            done++;
                        }
                        strip.recycle();
                        progress.onProgress((int) (100 * done / total));
                    }
                }
            }
        } finally {
            decoder.recycle();
        }
    }

    private static int ceil(int value, int span) {
        return (int) (((long) value + span - 1) / span);
    }

    private static void writeTile(Bitmap strip, int left, File file) throws IOException {
        // A sliver narrower than one sample decodes to less than a tile.
        int width = Math.max(1, Math.min(PlanGeometry.TILE, strip.getWidth() - left));
        Bitmap tile = Bitmap.createBitmap(width, Math.min(PlanGeometry.TILE, strip.getHeight()),
                Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(tile);
        canvas.drawColor(Color.WHITE); // transparent plans would turn black in JPEG
        canvas.drawBitmap(strip, -left, 0, null);
        write(tile, file);
        tile.recycle();
    }

    private static void write(Bitmap bitmap, File file) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw new IOException("Cannot write tile");
        }
    }

    private static int rotation(File source) {
        try {
            int o = new ExifInterface(source.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (IOException ignored) {
            // no EXIF data
        }
        return 0;
    }

    public static String displayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // some providers do not answer
        }
        return "Plan";
    }
}
