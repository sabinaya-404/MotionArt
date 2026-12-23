package com.starboii.motionart;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;

/** Companion screen: setup guidance, detection status, surface toggles,
 *  baked-animation preview, and hook health. */
public class MainActivity extends Activity {

    private static final String PREFS = "bridge_proof";

    private TextView listenerStatus;
    private TextView hookHealth;

    @Override
    protected void onResume() {
        super.onResume();
        refreshListenerStatus();
        refreshHookHealth();
    }

    /** Shows the baked animation for the current track in-app, to tell a bad
     *  GIF apart from a SystemUI binding problem. */
    private void refreshBakedPreview(TrackIdentity identity) {
        android.widget.ImageView preview = findViewById(R.id.bakedPreview);
        if (preview == null) return;
        pl.droidsonroids.gif.GifDrawable next = null;
        if (identity != null) {
            try {
                PayloadEnvelope baked = ArtworkCache.getInstance(this)
                        .getVariant(identity.trackKey, ArtworkCache.BAKED_VARIANT);
                if (baked != null) {
                    next = new pl.droidsonroids.gif.GifDrawable(baked.data);
                    next.start();
                }
            } catch (Throwable t) {
                next = null;
            }
        }
        // Release the previous preview's native resources before swapping.
        android.graphics.drawable.Drawable previous = preview.getDrawable();
        if (previous instanceof pl.droidsonroids.gif.GifDrawable
                && previous != next) {
            ((pl.droidsonroids.gif.GifDrawable) previous).recycle();
        }
        preview.setImageDrawable(next);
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
        TrackIdentity identity = null;
        if (granted) {
            identity = PlaybackListenerService.currentIdentity();
            if (identity != null) {
                statusText += "\nNow: " + identity.title + " - " + identity.artist
                        + (PlaybackListenerService.isCurrentPlaying() ? " (playing)" : " (paused)");
            } else {
                statusText += "\nNo active track detected.";
            }
        }
        boolean motionEnabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean("motionart_enabled", true);
        String reasonText;
        if (!granted) {
            reasonText = "Detection off (notification access not granted)";
        } else if (!motionEnabled) {
            reasonText = "MotionArt disabled in companion settings";
        } else if (identity == null) {
            reasonText = "No active track";
        } else {
            reasonText = ArtworkOutcome.reasonFor(
                    PlaybackListenerService.currentOutcome(), identity).displayText;
        }
        statusText += "\nArtwork: " + reasonText;
        listenerStatus.setText(statusText);
        refreshBakedPreview(identity);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        // Warm the shared cache instance so its index is ready for the listener.
        ArtworkCache.getInstance(this);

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
        Switch batterySaverSwitch = findViewById(R.id.batterySaverSwitch);
        SharedPreferences batterySaverPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        batterySaverSwitch.setChecked(
                batterySaverPrefs.getBoolean("battery_saver_enabled", false));
        batterySaverSwitch.setOnCheckedChangeListener((button, checked) -> {
            batterySaverPrefs.edit().putBoolean("battery_saver_enabled", checked).apply();
            status.setText(checked
                    ? "Artwork will pause while Battery Saver is on."
                    : "Battery Saver pause off.");
        });
    }
}
