package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.time.Duration;

import nisargpatel.deadreckoning.activity.MainContainerActivity;
import nisargpatel.deadreckoning.activity.TripActivity;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.service.TrackingService;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.view.TripText;

/** From the end of a recording to its page. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {22, 35})
public class TripPageTest {

    private final Context context = ApplicationProvider.getApplicationContext();
    private TrackingService service;

    @Before
    public void setUp() {
        service = BoundService.provide();
        AppSettings settings = new AppSettings(context);
        settings.setGuideShown();
        settings.setPermissionsAsked();
        settings.setNoGps(true);
    }

    private static void idle() throws Exception {
        for (int i = 0; i < 3; i++) { // the disk thread and the screen answer each other
            TripStorage.IO.submit(() -> {}).get();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private void walk(int steps) {
        for (int i = 0; i < steps; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            service.getEngine().onStep(SystemClock.elapsedRealtime());
        }
    }

    /** Records, taps "Finish" and opens what the map opens. */
    private ActivityController<TripActivity> finishARecording() throws Exception {
        ActivityController<MainContainerActivity> c = Robolectric.buildActivity(MainContainerActivity.class).setup();
        idle();
        service.startRecording(48.0, 2.0);
        walk(20);
        assertEquals(View.VISIBLE, c.get().findViewById(R.id.panel).getVisibility());
        c.get().findViewById(R.id.buttonFinish).performClick();
        assertFalse(service.isRecording());
        idle();
        Intent page = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertNotNull(page);
        assertEquals(TripActivity.class.getName(), page.getComponent().getClassName());
        ActivityController<TripActivity> trip = Robolectric.buildActivity(TripActivity.class, page).setup();
        idle();
        assertEquals(View.VISIBLE, trip.get().findViewById(R.id.buttonKeep).getVisibility());
        return trip;
    }

    private Trip onlyTrip() {
        assertEquals(1, new TripStorage(context).getSummaries().size());
        return new TripStorage(context).getAllTrips().get(0);
    }

    @Test
    public void aFinishedTripIsNamed() throws Exception {
        ActivityController<TripActivity> page = finishARecording();
        assertNull(onlyTrip().getName());
        assertFalse(TripText.title(context, onlyTrip()).isEmpty());
        ((EditText) page.get().findViewById(R.id.editTripName)).setText("Cave");
        page.get().findViewById(R.id.buttonKeep).performClick();
        assertTrue(page.get().isFinishing());
        page.pause().stop();
        idle();
        assertEquals("Cave", onlyTrip().getName());
        assertEquals(21, onlyTrip().getPathPoints().size());
    }

    @Test
    public void aTripStoppedByMistakeGoesOn() throws Exception {
        ActivityController<TripActivity> page = finishARecording();
        String id = onlyTrip().getId();
        ((EditText) page.get().findViewById(R.id.editTripName)).setText("Cave");
        page.get().findViewById(R.id.buttonGoOn).performClick();
        assertTrue(page.get().isFinishing());
        page.pause().stop();
        assertTrue(service.isRecording(id));
        walk(10);
        service.stopRecording();
        idle();
        assertEquals("Cave", onlyTrip().getName());
        assertEquals(30, onlyTrip().getTotalSteps());
        assertEquals(id, onlyTrip().getId());
    }

    @Test
    public void aUselessTripIsDeletedAfterAQuestion() throws Exception {
        ActivityController<TripActivity> page = finishARecording();
        page.get().findViewById(R.id.buttonDelete).performClick();
        idle();
        assertEquals("not without asking", 1, new TripStorage(context).getSummaries().size());
        Dialog question = ShadowDialog.getLatestDialog();
        ((androidx.appcompat.app.AlertDialog) question).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        idle();
        assertTrue(page.get().isFinishing());
        page.pause().stop();
        idle();
        assertEquals(0, new TripStorage(context).getSummaries().size());
        assertNull("nor does the map show it any more", service.getEngine());
    }
}
