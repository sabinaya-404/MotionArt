package com.starboii.motionart;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import java.io.InputStream;

/** Minimal companion screen for the IPC proof: one button, one status line. */
public class MainActivity extends Activity {

    private static final String PREFS = "bridge_proof";
    private static final String KEY_GENERATION = "generation";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        TextView status = findViewById(R.id.statusText);
        Button send = findViewById(R.id.sendButton);
        send.setOnClickListener(v -> {
            try {
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                long generation = prefs.getLong(KEY_GENERATION, 0) + 1;
                prefs.edit().putLong(KEY_GENERATION, generation).apply();

                byte[] bytes;
                try (InputStream in = getResources().openRawResource(R.raw.synthetic_animation)) {
                    bytes = in.readAllBytes();
                }
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, "synthetic-test-track", PayloadEnvelope.FORMAT_GIF, bytes);
                boolean stored = LatestArtwork.put(env);
                status.setText(stored
                        ? "Sent generation " + generation + " (" + bytes.length
                          + " bytes). Now lock the phone and play music."
                        : "Rejected: generation " + generation + " was not newer.");
            } catch (Throwable t) {
                status.setText("Failed: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        });
    }
}
