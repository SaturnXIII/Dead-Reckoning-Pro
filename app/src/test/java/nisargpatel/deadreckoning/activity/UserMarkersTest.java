package nisargpatel.deadreckoning.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Overlay;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.model.MarkerType;
import nisargpatel.deadreckoning.storage.MarkerStorage;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {22, 35})
public class UserMarkersTest {

    private final Context app = ApplicationProvider.getApplicationContext();
    private final MarkerStorage storage = new MarkerStorage(app);
    private MapView map;

    @Before
    public void savedByAnOlderVersion() {
        app.getSharedPreferences("MarkerStorage", 0).edit().putString("markers",
                "[{\"id\":\"a\",\"latitude\":48.0,\"longitude\":2.0,\"label\":\"Chez moi\",\"emoji\":\"\uD83C\uDFE0\",\"createdAt\":1},"
                        + "{\"id\":\"b\",\"latitude\":48.001,\"longitude\":2.0,\"emoji\":\"\uD83D\uDCCD\",\"createdAt\":2}]").commit();
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).get();
        map = new MapView(new ContextThemeWrapper(activity, R.style.AppTheme));
        map.getOverlayManager().getTilesOverlay().setEnabled(false);
        map.layout(0, 0, 400, 400);
        map.getController().setZoom(18.0);
        map.getController().setCenter(new GeoPoint(48.0, 2.0));
    }

    private List<Marker> pins() {
        List<Marker> pins = new ArrayList<>();
        for (Overlay o : map.getOverlays()) if (o instanceof Marker) pins.add((Marker) o);
        return pins;
    }

    /** A finger on the head of the pin which stands in the middle of the map. */
    private AlertDialog tapPin() {
        map.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(400, 400, android.graphics.Bitmap.Config.ARGB_8888)));
        MotionEvent e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 200, 175, 0);
        assertTrue(map.getOverlayManager().onSingleTapConfirmed(e, map));
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static void press(AlertDialog dialog, int button) {
        dialog.getButton(button).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void oldEmojisBecomeSymbols() {
        assertEquals(MarkerType.HOME, storage.getAllMarkers().get(0).getType());
        assertEquals(MarkerType.POINT, storage.getAllMarkers().get(1).getType());
        new UserMarkers(map);
        assertEquals(2, pins().size());
        assertEquals("Chez moi", pins().get(0).getTitle());
    }

    @Test
    public void tapOffersToDelete() {
        new UserMarkers(map);
        press(tapPin(), DialogInterface.BUTTON_NEUTRAL);
        assertEquals(1, pins().size());
        assertEquals(1, storage.getAllMarkers().size());
        assertEquals("b", storage.getAllMarkers().get(0).getId());
        assertEquals("the other one keeps its place", 48.001, storage.getAllMarkers().get(0).getLatitude(), 0);
    }

    @Test
    public void closingChangesNothing() {
        new UserMarkers(map);
        press(tapPin(), DialogInterface.BUTTON_POSITIVE);
        assertEquals(2, storage.getAllMarkers().size());
    }

    @Test
    public void tapThenEditChangesSymbolAndName() {
        new UserMarkers(map);
        AlertDialog info = tapPin();
        press(info, DialogInterface.BUTTON_NEGATIVE);
        AlertDialog edit = (AlertDialog) ShadowDialog.getLatestDialog();
        ViewGroup grid = edit.findViewById(R.id.markerTypes);
        assertTrue("its symbol is selected", cell(grid, MarkerType.HOME).isSelected());
        assertEquals("Chez moi", ((EditText) edit.findViewById(R.id.editMarkerLabel)).getText().toString());
        cell(grid, MarkerType.WATER).performClick();
        assertFalse(cell(grid, MarkerType.HOME).isSelected());
        ((EditText) edit.findViewById(R.id.editMarkerLabel)).setText(" ");
        press(edit, DialogInterface.BUTTON_POSITIVE);
        assertEquals(MarkerType.WATER, storage.getAllMarkers().get(0).getType());
        assertEquals("a", storage.getAllMarkers().get(0).getId());
        assertEquals("named after its symbol", app.getString(R.string.mark_water), pins().get(0).getTitle());
        assertEquals(2, pins().size());
    }

    @Test
    public void newMarkerIsSavedWithItsSymbol() {
        UserMarkers markers = new UserMarkers(map);
        boolean[] closed = {false};
        markers.add(new GeoPoint(48.0, 2.001), () -> closed[0] = true);
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        cell(dialog.findViewById(R.id.markerTypes), MarkerType.DANGER).performClick();
        press(dialog, DialogInterface.BUTTON_POSITIVE);
        assertTrue(closed[0]);
        assertEquals(3, pins().size());
        assertEquals(MarkerType.DANGER, new MarkerStorage(app).getAllMarkers().get(2).getType());
        markers.clear();
        assertEquals(0, pins().size());
        assertEquals(0, storage.getAllMarkers().size());
    }

    @Test
    public void theCoordinatesOfAMarkerCanBeCopied() {
        new UserMarkers(map);
        AlertDialog info = tapPin();
        assertEquals("48.00000, 2.00000", ((TextView) info.findViewById(R.id.textPlace)).getText().toString());
        info.findViewById(R.id.buttonCopyPlace).performClick();
        assertEquals("48.00000, 2.00000", copied());
    }

    @Test
    public void aNewMarkerShowsAndCopiesThePointThatWasTapped() {
        new UserMarkers(map).add(new GeoPoint(48.0, 2.001), null);
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("48.00000, 2.00100", ((TextView) dialog.findViewById(R.id.textPlace)).getText().toString());
        dialog.findViewById(R.id.buttonCopyPlace).performClick();
        assertEquals("48.00000, 2.00100", copied());
    }

    private String copied() {
        ClipboardManager clipboard = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
        return clipboard.getPrimaryClip().getItemAt(0).getText().toString();
    }

    private static android.view.View cell(ViewGroup grid, MarkerType type) {
        return ((ViewGroup) grid.getChildAt(type.ordinal() / 6)).getChildAt(type.ordinal() % 6);
    }
}
