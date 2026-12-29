package nisargpatel.deadreckoning.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import nisargpatel.deadreckoning.BoundService;
import nisargpatel.deadreckoning.activity.MainContainerActivity;
import nisargpatel.deadreckoning.preferences.AppSettings;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {22, 35})
public class UpdatesTest {

    private final String realAddress = Updates.address;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile String answer;
    private volatile int code = 200;
    private ServerSocket server;
    private AppSettings settings;
    private String result;

    @Before
    public void serve() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream()));
                    for (String line = in.readLine(); line != null && !line.isEmpty(); ) line = in.readLine();
                    requests.incrementAndGet();
                    byte[] body = answer.getBytes(StandardCharsets.UTF_8);
                    client.getOutputStream().write(("HTTP/1.1 " + code + " X\r\nContent-Length: " + body.length
                            + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    client.getOutputStream().write(body);
                } catch (IOException e) {
                    // closed at the end of the test
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
        Updates.address = "http://127.0.0.1:" + server.getLocalPort() + "/latest";
        BoundService.provide();
        settings = new AppSettings(ApplicationProvider.getApplicationContext());
        settings.setGuideShown();
        settings.setPermissionsAsked();
    }

    @After
    public void stop() throws IOException {
        server.close();
        Updates.address = realAddress;
    }

    private String check() throws Exception {
        result = null;
        Updates.check(new Updates.Listener() {
            @Override
            public void onChecked(String tag) {
                result = "tag " + tag;
            }

            @Override
            public void onFailed() {
                result = "failed";
            }
        });
        for (int i = 0; i < 500 && result == null; i++) {
            Thread.sleep(10);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        return result;
    }

    /** Opens the map, waits for an answer if one is due, and returns the dialog shown. */
    private AlertDialog openMap(boolean asks) throws Exception {
        ShadowDialog.reset();
        int before = requests.get();
        ActivityController<MainContainerActivity> c = Robolectric.buildActivity(MainContainerActivity.class).setup();
        for (int i = 0; i < (asks ? 500 : 20) && ShadowDialog.getLatestDialog() == null; i++) {
            Thread.sleep(10);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(asks ? before + 1 : before, requests.get());
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        if (dialog != null) {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent page = Shadows.shadowOf(c.get()).getNextStartedActivity();
            assertEquals("https://github.com/SaturnXIII/Dead-Reckoning-Pro/releases/tag/v99.0", page.getDataString());
        }
        c.pause().stop().destroy();
        return dialog;
    }

    @Test
    public void comparesVersionNumbers() {
        assertTrue(Updates.isNewer("v3.1", "3.0"));
        assertTrue(Updates.isNewer("v3.10", "3.9"));
        assertTrue(Updates.isNewer("4", "3.9.9"));
        assertTrue(Updates.isNewer("v3.0.1", "3.0"));
        assertFalse(Updates.isNewer("v3.0", "3.0"));
        assertFalse(Updates.isNewer("v3.0.0", "3.0"));
        assertFalse(Updates.isNewer("v2.9", "3.0"));
        assertFalse("the tags used until now", Updates.isNewer("build-17", "3.0"));
        assertFalse(Updates.isNewer("Last", "3.0"));
        assertFalse(Updates.isNewer("v4.0-beta", "3.0"));
    }

    @Test
    public void understandsTheAnswers() throws Exception {
        answer = "{\"tag_name\":\"v99.0\",\"name\":\"x\"}";
        assertEquals("tag v99.0", check());
        answer = "{\"tag_name\":\"build-1\"}";
        assertEquals("tag null", check());
        answer = "<html>Wi-Fi login</html>";
        assertEquals("failed", check());
        answer = "{\"tag_name\":null}";
        assertEquals("failed", check());
        answer = "{\"message\":\"rate limit\"}";
        code = 403;
        assertEquals("failed", check());
        server.close();
        assertEquals("failed", check());
    }

    @Test
    public void theMapProposesOnceADay() throws Exception {
        answer = "{\"tag_name\":\"v99.0\"}";
        assertNotNull(openMap(true));
        assertNull("already asked today", openMap(false));
        settings.setUpdateCheckTime(0);
        assertNotNull(openMap(true));
    }

    @Test
    public void nothingIsAskedWhenTurnedOffOrDuringARecording() throws Exception {
        answer = "{\"tag_name\":\"v99.0\"}";
        settings.setActiveTrip("a trip");
        assertNull(openMap(false));
        settings.setActiveTrip(null);
        ApplicationProvider.getApplicationContext().getSharedPreferences(AppSettings.FILE, 0)
                .edit().putBoolean("check_updates", false).commit();
        assertNull(openMap(false));
    }

    @Test
    public void laterIsRespectedForAWeek() {
        long now = System.currentTimeMillis(), day = 24 * 3600_000L;
        assertTrue(Updates.shouldPropose(settings, "v99.0"));
        settings.postponeUpdate("v99.0", now - 2 * day);
        assertFalse(Updates.shouldPropose(settings, "v99.0"));
        assertTrue("an even newer one", Updates.shouldPropose(settings, "v99.1"));
        settings.postponeUpdate("v99.0", now - 8 * day);
        assertTrue(Updates.shouldPropose(settings, "v99.0"));
    }
}
