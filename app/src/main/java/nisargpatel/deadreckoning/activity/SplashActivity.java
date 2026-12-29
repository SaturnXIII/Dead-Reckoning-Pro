package nisargpatel.deadreckoning.activity;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.view.SplashView;

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends AppCompatActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable openMain = () -> {
        if (isFinishing()) return;
        startActivity(new Intent(this, MainContainerActivity.class));
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_splash);
        WindowCompat.getInsetsController(getWindow(), findViewById(R.id.splashRoot))
                .hide(WindowInsetsCompat.Type.systemBars());

        View icon = findViewById(R.id.icon);
        icon.setScaleX(0.6f);
        icon.setScaleY(0.6f);
        icon.setAlpha(0);
        icon.animate().alpha(1).scaleX(1).scaleY(1).setDuration(600)
                .setInterpolator(new OvershootInterpolator(1.6f)).start();
        rise(R.id.title, 150);
        rise(R.id.textPro, 300);
        rise(R.id.textTagline, 420);
        rise(R.id.textDeveloper, 600);
        ((SplashView) findViewById(R.id.splashView)).start();

        findViewById(R.id.splashRoot).setOnClickListener(v -> open(0)); // no need to wait
        open(SplashView.DURATION_MS + 200);
    }

    private void open(long delay) {
        handler.removeCallbacks(openMain);
        handler.postDelayed(openMain, delay);
    }

    private void rise(int id, long delay) {
        View v = findViewById(id);
        v.setAlpha(0);
        v.setTranslationY(24 * getResources().getDisplayMetrics().density);
        v.animate().alpha(1).translationY(0).setStartDelay(delay).setDuration(500)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(openMain);
        super.onDestroy();
    }
}
