package com.starboii.motionart;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;

import java.io.InputStream;

/** Minimal companion screen for the IPC proof: one button, one status line. */
public class MainActivity extends Activity {

    private static final String PREFS = "bridge_proof";
    private static final String KEY_GENERATION = "generation";

    private ArtworkCache cache;
    private TextView listenerStatus;
    private TextView hookHealth;
    private GenerationCounter generationCounter;

    @Override
    protected void onResume() {
        super.onResume();
        refreshListenerStatus();
        refreshHookHealth();
    }

    private void refreshHookHealth() {
        if (hookHealth != null) hookHealth.setText(HookHealthReader.snapshotText());
    }

    private void refreshListenerStatus() {
        if (listenerStatus == null) return;
        String enabled = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        boolean granted = ListenerGrantCheck.isGranted(enabled, getPackageName());
        boolean connected = PlaybackListenerService.isConnected();
        String statusText = !granted
                ? "Notification access: not granted. Playback detection is off."
                : connected
                    ? "Notification access: granted (listener connected)."
                    : "Notification access: granted (listener reconnecting).";
        if (granted) {
            TrackIdentity identity = PlaybackListenerService.currentIdentity();
            if (identity != null) {
                statusText += "\nNow: " + identity.title + " - " + identity.artist
                        + (PlaybackListenerService.isCurrentPlaying() ? " (playing)" : " (paused)");
            } else {
                statusText += "\nNo active track detected.";
            }
        }
        listenerStatus.setText(statusText);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        cache = ArtworkCache.getInstance(this);
        SharedPreferences generationPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        generationCounter = new GenerationCounter(
                new PrefsGenerationStore(generationPrefs, KEY_GENERATION));

        TextView status = findViewById(R.id.statusText);
        hookHealth = findViewById(R.id.hookHealthText);
        HookHealthReader.start(this);
        listenerStatus = findViewById(R.id.listenerStatusText);
        Button autostart = findViewById(R.id.autostartButton);
        autostart.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.setComponent(new android.content.ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"));
                startActivity(intent);
            } catch (Throwable t) {
                status.setText("Could not open autostart settings: " + t.getMessage()
                        + ". Open the Security app and enable MotionArt under Autostart manually.");
            }
        });
        Button grant = findViewById(R.id.grantButton);
        grant.setOnClickListener(v -> startActivity(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        Switch masterSwitch = findViewById(R.id.masterSwitch);
        SharedPreferences masterPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        masterSwitch.setChecked(masterPrefs.getBoolean("motionart_enabled", true));
        masterSwitch.setOnCheckedChangeListener((button, checked) -> {
            masterPrefs.edit().putBoolean("motionart_enabled", checked).apply();
            status.setText(checked
                    ? "MotionArt enabled."
                    : "MotionArt disabled. Stock artwork will be restored everywhere.");
        });
        Switch shadeSwitch = findViewById(R.id.shadeSwitch);
        SharedPreferences shadePrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        shadeSwitch.setChecked(shadePrefs.getBoolean("shade_enabled", false));
        shadeSwitch.setOnCheckedChangeListener((button, checked) -> {
            shadePrefs.edit().putBoolean("shade_enabled", checked).apply();
            status.setText(checked
                    ? "Notification shade animation on."
                    : "Notification shade animation off (static artwork). Lock screen always animates.");
        });
        Button sendLarge = findViewById(R.id.sendLargeButton);
        sendLarge.setOnClickListener(v -> {
            try {
                long generation = generationCounter.next();
                byte[] bytes;
                try (InputStream in = getResources().openRawResource(R.raw.large_test_animation)) {
                    bytes = in.readAllBytes();
                }
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, "synthetic-test-track", PayloadEnvelope.FORMAT_GIF, bytes);
                LatestArtwork.put(env);
                cache.put(env);
                status.setText("Large payload gen=" + generation + " (" + bytes.length
                        + " bytes, shared memory). Now lock the phone and play music.");
            } catch (Throwable t) {
                status.setText("Failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        });
        Button send = findViewById(R.id.sendButton);
        send.setOnClickListener(v -> {
            try {
                long generation = generationCounter.next();

                byte[] bytes;
                try (InputStream in = getResources().openRawResource(R.raw.synthetic_animation)) {
                    bytes = in.readAllBytes();
                }
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, "synthetic-test-track", PayloadEnvelope.FORMAT_GIF, bytes);
                boolean stored = LatestArtwork.put(env);
                String cacheNote = "";
                try {
                    cache.put(env);
                    cacheNote = " Cached encrypted.";
                } catch (Throwable cacheError) {
                    cacheNote = " Cache write failed: " + cacheError.getMessage();
                }
                status.setText(stored
                        ? "Sent generation " + generation + " (" + bytes.length
                          + " bytes)." + cacheNote + " Now lock the phone and play music."
                        : "Rejected: generation " + generation + " was not newer." + cacheNote);
            } catch (Throwable t) {
                status.setText("Failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        });
    }
}
