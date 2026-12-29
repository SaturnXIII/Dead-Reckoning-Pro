package nisargpatel.deadreckoning;

import android.app.Application;
import android.content.ComponentName;

import androidx.test.core.app.ApplicationProvider;

import org.robolectric.Robolectric;
import org.robolectric.Shadows;

import nisargpatel.deadreckoning.service.TrackingService;

/** Robolectric binds to nothing by default: hand the screens a real tracking service. */
public final class BoundService {
    public static TrackingService provide() {
        Application app = ApplicationProvider.getApplicationContext();
        TrackingService service = Robolectric.buildService(TrackingService.class).create().get();
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
                new ComponentName(app, TrackingService.class), service.onBind(null));
        return service;
    }
}
