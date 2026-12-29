package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import nisargpatel.deadreckoning.activity.GuideActivity;
import nisargpatel.deadreckoning.activity.MainContainerActivity;
import nisargpatel.deadreckoning.activity.StepsActivity;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.plan.PointPickerActivity;
import nisargpatel.deadreckoning.service.TrackingService;
import nisargpatel.deadreckoning.storage.TripStorage;

/** Every screen opens on the oldest and on a recent Android. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {22, 23, 35})
public class ScreensTest {

    @Before
    public void bindService() {
        BoundService.provide();
    }

    private static void open(Class<? extends android.app.Activity> screen) {
        ActivityController<?> c = Robolectric.buildActivity(screen).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        c.pause().stop().destroy();
    }

    @Test
    public void screensOpen() {
        open(MainContainerActivity.class);
        open(GuideActivity.class);
        open(StepsActivity.class);
        open(PointPickerActivity.class);
        open(nisargpatel.deadreckoning.map.ZoneActivity.class);
    }

    @Test
    public void tabsSurviveRecreationWithoutStackingFragments() {
        ActivityController<MainContainerActivity> c = Robolectric.buildActivity(MainContainerActivity.class).setup();
        BottomNavigationView nav = c.get().findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(R.id.nav_settings);
        nav.setSelectedItemId(R.id.nav_calibrate);
        nav.setSelectedItemId(R.id.nav_history);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(4, c.get().getSupportFragmentManager().getFragments().size());
        c.recreate();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(4, c.get().getSupportFragmentManager().getFragments().size());
        nav = c.get().findViewById(R.id.bottomNavigation);
        assertEquals(R.id.nav_history, nav.getSelectedItemId());
        assertTrue(c.get().getSupportFragmentManager().findFragmentByTag("history").isResumed());
        c.get().getOnBackPressedDispatcher().onBackPressed();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("back leads to the map first", R.id.nav_map, nav.getSelectedItemId());
        assertTrue(c.get().getSupportFragmentManager().findFragmentByTag("map").isResumed());
        assertFalse(c.get().isFinishing());
        c.pause().stop().destroy();
    }

    @Test
    public void recordingWithoutGpsIsSaved() throws Exception {
        TrackingService service = Robolectric.buildService(TrackingService.class).create().get();
        service.startRecording(48.0, 2.0);
        assertTrue(service.isRecording());
        String id = service.getEngine().getTrip().getId();
        service.stopRecording();
        TripStorage.IO.submit(() -> {}).get();
        Trip saved = new TripStorage(ApplicationProvider.getApplicationContext()).getTrip(id);
        assertNotNull(saved);
        assertEquals(1, saved.getPathPoints().size());
    }

    @Test
    public void firstOpeningShowsTheHelpThenAsksForPermissions() {
        ActivityController<MainContainerActivity> c = Robolectric.buildActivity(MainContainerActivity.class).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        android.content.Intent help = Shadows.shadowOf(c.get()).getNextStartedActivity();
        assertEquals(GuideActivity.class.getName(), help.getComponent().getClassName());
        assertTrue("one thing at a time", ShadowDialog.getLatestDialog() == null);
        c.pause().stop().start().resume(); // back from the help
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("only once", Shadows.shadowOf(c.get()).getNextStartedActivity() == null);
        android.app.Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        dialog.dismiss();
        c.pause().stop().start().resume(); // only once
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(ShadowDialog.getLatestDialog().isShowing());
        c.pause().stop().destroy();
    }

    @Test
    public void notificationButtonsPauseAndStop() {
        ServiceController<TrackingService> c = Robolectric.buildService(TrackingService.class).create();
        TrackingService service = c.get();
        service.startRecording(48.0, 2.0);
        service.onStartCommand(new Intent("pause"), 0, 1);
        assertTrue(service.isPaused());
        service.onStartCommand(new Intent("resume"), 0, 2);
        assertFalse(service.isPaused());
        assertTrue(service.isRecording());
        service.onStartCommand(new Intent("stop"), 0, 3);
        assertFalse(service.isRecording());
    }
}
