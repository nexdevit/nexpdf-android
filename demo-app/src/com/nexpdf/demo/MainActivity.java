package com.nexpdf.demo;

import com.nexpdf.ui.NexPdfReaderActivity;

/**
 * The demo is the SDK reader with its defaults. A configuration (sdks/ui-config/schema.json) can be
 * bundled as assets/nexpdf_ui_config.json or passed with NexPdfReaderActivity.EXTRA_CONFIG, e.g.
 *   adb shell am start -n com.nexpdf.demo/.MainActivity --es com.nexpdf.ui.CONFIG '{"modeConfig":{"readOnly":true}}'
 * Reader events are written to logcat (tag NexPdfEvent).
 */
public class MainActivity extends NexPdfReaderActivity {
    static {
        setEventListener((type, data) -> android.util.Log.i("NexPdfEvent", type + " " + data));
    }
}
