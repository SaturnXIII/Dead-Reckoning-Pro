package nisargpatel.deadreckoning.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Overlay;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowDialog;

import nisargpatel.deadreckoning.BoundService;
import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.plan.PointPickerActivity;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.service.TrackingService;

/** Issue 1: without GPS, a position known from a map is typed in. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {22, 35})
public class CoordinateEntryTest {

    private TrackingService service;
    private ActivityController<MainContainerActivity> controller;

    @Before
    public void openTheMap() {
        service = BoundService.provide();
        AppSettings settings = new AppSettings(ApplicationProvider.getApplicationContext());
        settings.setGuideShown();
        settings.setPermissionsAsked();
        settings.setNoGps(true);
        Shadows.shadowOf((android.app.Application) ApplicationProvider.getApplicationContext()).grantPermissions(
                android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION,
                android.Manifest.permission.ACTIVITY_RECOGNITION, android.Manifest.permission.POST_NOTIFICATIONS);
        controller = Robolectric.buildActivity(MainContainerActivity.class).setup();
        idle();
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** Status at the top of the map, then "Enter coordinates". */
    private AlertDialog openDialog() {
        controller.get().findViewById(R.id.cardStatus).performClick();
        idle();
        Dialog sheet = ShadowDialog.getLatestDialog();
        assertNotNull(sheet.findViewById(R.id.buttonCoordinates));
        sheet.findViewById(R.id.buttonCoordinates).performClick();
        idle();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static void type(AlertDialog dialog, String text) {
        ((EditText) dialog.findViewById(R.id.editCoordinates)).setText(text);
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        idle();
    }

    private Marker startMarker() {
        String title = ApplicationProvider.getApplicationContext().getString(R.string.here_title);
        for (Overlay o : ((org.osmdroid.views.MapView) controller.get().findViewById(R.id.mapView)).getOverlays()) {
            if (o instanceof Marker && title.equals(((Marker) o).getTitle())) return (Marker) o;
        }
        throw new AssertionError("no start marker");
    }

    @Test
    public void typedCoordinatesBecomeTheStartOfTheNextRecording() {
        assertFalse(startMarker().isEnabled());
        AlertDialog dialog = openDialog();
        type(dialog, "45°45'50.4\"N 4°50'08.5\"E");
        assertFalse("the dialog is done", dialog.isShowing());
        assertTrue(startMarker().isEnabled());
        assertEquals(45.7640, startMarker().getPosition().getLatitude(), 1e-4);
        assertEquals(4.8357, startMarker().getPosition().getLongitude(), 1e-4);

        controller.get().findViewById(R.id.buttonStart).performClick();
        idle();
        assertTrue(service.isRecording());
        double[] p = service.getEngine().getPosition();
        assertEquals("the recording starts there", 45.7640, p[0], 1e-4);
        assertEquals(4.8357, p[1], 1e-4);
    }

    @Test
    public void onTheWayTheyCorrectThePosition() {
        service.startRecording(45.0, 4.0);
        idle();
        type(openDialog(), "45.7640, 4.8357");
        double[] p = service.getEngine().getPosition();
        assertEquals(45.7640, p[0], 1e-4);
        assertEquals(4.8357, p[1], 1e-4);
        assertFalse("not a start point while recording", startMarker().isEnabled());
    }

    /** The map opens under a cross instead of typing numbers. */
    @Test
    public void theyChooseThePointOnTheMap() {
        AlertDialog dialog = openDialog();
        dialog.findViewById(R.id.buttonPickOnMap).performClick();
        idle();
        assertFalse("the map takes the whole screen", dialog.isShowing());

        ShadowActivity.IntentForResult started = Shadows.shadowOf(controller.get()).getNextStartedActivityForResult();
        assertNotNull(started);
        assertEquals(PointPickerActivity.class.getName(), started.intent.getComponent().getClassName());
        Shadows.shadowOf(controller.get()).receiveResult(started.intent, Activity.RESULT_OK,
                new Intent().putExtra(PointPickerActivity.LAT, 45.7640).putExtra(PointPickerActivity.LON, 4.8357));
        idle();

        AlertDialog back = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("the chosen point comes back to be confirmed", "45.76400, 4.83570",
                ((EditText) back.findViewById(R.id.editCoordinates)).getText().toString());
        back.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(startMarker().isEnabled());
        assertEquals(45.7640, startMarker().getPosition().getLatitude(), 1e-4);
        assertEquals(4.8357, startMarker().getPosition().getLongitude(), 1e-4);
    }

    @Test
    public void textThatIsNotAPositionKeepsTheDialogOpen() {
        AlertDialog dialog = openDialog();
        type(dialog, "somewhere over there");
        assertTrue("so it can be corrected", dialog.isShowing());
        assertFalse(startMarker().isEnabled());
        type(dialog, "45.7640, 4.8357");
        assertFalse(dialog.isShowing());
        assertTrue(startMarker().isEnabled());
    }
}
