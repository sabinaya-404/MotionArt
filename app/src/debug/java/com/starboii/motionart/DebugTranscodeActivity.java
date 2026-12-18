package com.starboii.motionart;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

import java.io.File;

/**
 * Debug-only entry point so the transcode path can be driven over adb
 * without playing a track:
 *
 * adb shell am start -n com.starboii.motionart/.DebugTranscodeActivity \
 *     --es title "Blinding Lights" --es artist "The Weeknd"
 * adb shell am start -n com.starboii.motionart/.DebugTranscodeActivity \
 *     --es url "https://..."
 */
public class DebugTranscodeActivity extends Activity {
    private static final String TAG = "MotionArt";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Bundle extras = getIntent() == null ? null : getIntent().getExtras();
        String url = extras == null ? null : extras.getString("url");
        String title = extras == null ? null : extras.getString("title");
        String artist = extras == null ? null : extras.getString("artist");
        new Thread(() -> {
            try {
                byte[] gif;
                if (url != null) {
                    File temp = File.createTempFile("debug-transcode", ".mp4", getCacheDir());
                    try {
                        if (!LiveArtworkFetcher.downloadSource(url, temp)) {
                            Log.w(TAG, "debug-transcode: download failed");
                            return;
                        }
                        gif = LiveArtworkFetcher.transcode(temp);
                    } finally {
                        //noinspection ResultOfMethodCallIgnored
                        temp.delete();
                    }
                } else {
                    TrackIdentity identity =
                            TrackIdentity.from(title, artist, null, 0);
                    if (identity == null) {
                        Log.w(TAG, "debug-transcode: need url or title+artist");
                        return;
                    }
                    gif = LiveArtworkFetcher.fetchLiveGif(this, identity);
                }
                if (gif != null && extras != null && extras.getBoolean("save")) {
                    // Lets a host pull the produced GIF (run-as) and inspect
                    // its frames off-device instead of guessing from logs.
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                            new File(getCacheDir(), "debug-live.gif"))) {
                        out.write(gif);
                    }
                    Log.i(TAG, "debug-transcode: saved debug-live.gif");
                }
                Log.i(TAG, "debug-transcode: result "
                        + (gif == null ? "null" : "bytes=" + gif.length));
            } catch (Throwable t) {
                Log.w(TAG, "debug-transcode: failed", t);
            } finally {
                finish();
            }
        }, "debug-transcode").start();
    }
}
