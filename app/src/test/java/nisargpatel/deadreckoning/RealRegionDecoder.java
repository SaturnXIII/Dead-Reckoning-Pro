package nisargpatel.deadreckoning;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** Robolectric's own version returns blank areas; this one returns the pixels of the file. */
@Implements(BitmapRegionDecoder.class)
public class RealRegionDecoder {

    private Bitmap image;

    @Implementation
    protected static BitmapRegionDecoder newInstance(String path, boolean shareable) {
        BitmapRegionDecoder decoder = Shadow.newInstanceOf(BitmapRegionDecoder.class);
        ((RealRegionDecoder) Shadow.extract(decoder)).image = BitmapFactory.decodeFile(path);
        return decoder;
    }

    @Implementation
    protected Bitmap decodeRegion(Rect area, BitmapFactory.Options options) {
        int sample = Math.max(1, options.inSampleSize);
        Bitmap region = Bitmap.createBitmap(image, area.left, area.top, area.width(), area.height());
        return Bitmap.createScaledBitmap(region, Math.max(1, area.width() / sample),
                Math.max(1, area.height() / sample), true);
    }

    @Implementation
    protected void recycle() {
    }
}
