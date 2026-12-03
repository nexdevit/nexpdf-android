package com.nexdevit.nexpdf.demo;

import android.os.Bundle;

import com.nexdevit.nexpdf.ui.NexPdfReaderActivity;

/**
 * The demo is the SDK reader with its defaults. A configuration (sdks/ui-config/schema.json) can be
 * bundled as assets/nexpdf_ui_config.json or passed with NexPdfReaderActivity.EXTRA_CONFIG, e.g.
 *   adb shell am start -n com.nexdevit.nexpdf.demo/.MainActivity --es com.nexdevit.nexpdf.ui.CONFIG '{"modeConfig":{"readOnly":true}}'
 * Reader events are written to logcat (tag NexPdfEvent). The on-device API check runs with
 *   adb shell am start -n com.nexdevit.nexpdf.demo/.MainActivity --ez selftest true
 * and reports to logcat (tag NexPdfSelfTest).
 */
public class MainActivity extends NexPdfReaderActivity {
    static {
        setEventListener((type, data) -> android.util.Log.i("NexPdfEvent", type + " " + data));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null && getIntent() != null && getIntent().getBooleanExtra("selftest", false)) {
            android.content.Context app = getApplicationContext();
            new Thread(() -> SelfTest.run(app), "nexpdf-selftest").start();
        }
    }
}
