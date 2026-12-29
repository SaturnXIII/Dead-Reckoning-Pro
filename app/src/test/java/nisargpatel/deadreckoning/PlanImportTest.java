package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

import nisargpatel.deadreckoning.plan.Plan;
import nisargpatel.deadreckoning.plan.PlanActivity;
import nisargpatel.deadreckoning.plan.PlanImporter;
import nisargpatel.deadreckoning.plan.PlanStore;
import nisargpatel.deadreckoning.plan.PlanTiles;

/** Real image decoding needs Robolectric's native graphics. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = RealRegionDecoder.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlanImportTest {

    @Before
    public void bindService() {
        BoundService.provide();
    }

    @Test
    public void largeImageIsTiledAndOpens() throws IOException {
        android.content.Context context = ApplicationProvider.getApplicationContext();
        File file = new File(context.getCacheDir(), "plan.png");
        Bitmap bitmap = Bitmap.createBitmap(5000, 1300, Bitmap.Config.ARGB_8888);
        try (OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        Plan plan = PlanImporter.importImage(context, Uri.fromFile(file), percent -> {});
        PlanStore store = new PlanStore(context);
        assertEquals(5000, plan.width());
        assertEquals(5, plan.levels);
        assertTrue(store.tileFile(plan.id, 0, 9, 2).isFile());
        assertTrue(store.tileFile(plan.id, 4, 0, 0).isFile());

        ActivityController<PlanActivity> c = Robolectric.buildActivity(PlanActivity.class,
                new Intent(context, PlanActivity.class).putExtra("plan_id", plan.id)).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        c.pause().stop().destroy();
        store.delete(plan.id);
    }

    /** Red, green / blue, yellow; a photo taken with the phone upright is stored turned. */
    @Test
    public void coloursAreInTheRightPlace() throws Exception {
        assertCorners(1, Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW);
        assertCorners(ExifInterface.ORIENTATION_ROTATE_90, Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN);
        assertCorners(ExifInterface.ORIENTATION_ROTATE_180, Color.YELLOW, Color.BLUE, Color.GREEN, Color.RED);
        assertCorners(ExifInterface.ORIENTATION_ROTATE_270, Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE);
    }

    private void assertCorners(int orientation, int... expected) throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        int w = 1700, h = 1100;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint();
        int[] stored = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        for (int i = 0; i < 4; i++) {
            paint.setColor(stored[i]);
            float x = i % 2 * w / 2f, y = i / 2 * h / 2f;
            canvas.drawRect(x, y, x + w / 2f, y + h / 2f, paint);
        }
        File file = new File(context.getCacheDir(), "photo.jpg");
        try (OutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
        ExifInterface exif = new ExifInterface(file.getPath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(orientation));
        exif.saveAttributes();

        Plan plan = PlanImporter.importImage(context, Uri.fromFile(file), percent -> {});
        PlanStore store = new PlanStore(context);
        PlanTiles tiles = new PlanTiles(store, plan, () -> {});
        for (float scale : new float[]{1, 0.4f, 0.1f}) {
            int sw = (int) (plan.width() * scale), sh = (int) (plan.height() * scale);
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            Bitmap screen = null;
            for (int i = 0; i < 20; i++) { // tiles load in the background
                screen = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                tiles.draw(new Canvas(screen), matrix, paint);
                Thread.sleep(20);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            for (int i = 0; i < 4; i++) {
                for (float d : new float[]{0.03f, 0.45f}) { // near the corner and near the middle
                    int x = (int) (sw * (i % 2 == 0 ? d : 1 - d)), y = (int) (sh * (i / 2 == 0 ? d : 1 - d));
                    assertClose("orientation " + orientation + " scale " + scale + " corner " + i,
                            expected[i], screen.getPixel(x, y));
                }
            }
        }
        store.delete(plan.id);
    }

    private static void assertClose(String what, int expected, int actual) {
        int error = Math.abs(Color.red(expected) - Color.red(actual))
                + Math.abs(Color.green(expected) - Color.green(actual))
                + Math.abs(Color.blue(expected) - Color.blue(actual)) + 255 - Color.alpha(actual);
        assertTrue(what + ": " + Integer.toHexString(actual), error < 40);
    }
}
