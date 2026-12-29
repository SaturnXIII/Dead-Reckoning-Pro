package nisargpatel.deadreckoning;

import android.app.Application;
import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;

import java.io.File;

import nisargpatel.deadreckoning.preferences.AppSettings;

public class DeadReckoningApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppCompatDelegate.setDefaultNightMode(AppSettings.nightMode(new AppSettings(this).getTheme()));
        initOSMDroid();
    }

    private void initOSMDroid() {
        IConfigurationProvider config = Configuration.getInstance();

        config.setUserAgentValue(getPackageName());

        File basePath = new File(getCacheDir(), "osmdroid");
        config.setOsmdroidBasePath(basePath);

        File tileCache = new File(basePath, "tiles");
        config.setOsmdroidTileCache(tileCache);

        config.setTileFileSystemCacheMaxBytes(100L * 1024 * 1024);
        config.setTileFileSystemCacheTrimBytes(80L * 1024 * 1024);

        config.setExpirationOverrideDuration(7 * 24 * 60 * 60 * 1000L);

        config.setAnimationSpeedDefault(500);
        config.setAnimationSpeedShort(250);

        config.load(this, getSharedPreferences("osmdroid", Context.MODE_PRIVATE));
    }
}
