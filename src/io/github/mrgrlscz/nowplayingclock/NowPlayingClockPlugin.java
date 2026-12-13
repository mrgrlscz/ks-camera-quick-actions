// SPDX-License-Identifier: Apache-2.0
package io.github.mrgrlscz.nowplayingclock;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/** Shows the time, date and battery level at the top of the screen, centered. */
public class NowPlayingClockPlugin implements KioskPlugin {
    private static final String KEY = "bar";
    private static final String SEP = "  \u00b7  ";

    // Distance from the top edge of the screen, in dp.
    private static final int TOP_OFFSET_LARGE = 0;
    private static final int TOP_OFFSET_SMALL = 4;

    private volatile PluginHost host;

    // Settings
    private volatile boolean onlyNowPlaying = true;
    private volatile boolean showTime = true;
    private volatile boolean use24h = true;
    private volatile boolean showDate = false;
    private volatile String dateFormat = "Short";
    private volatile boolean showBattery = true;
    private volatile boolean floating = false;
    private volatile int textColor = 0xFFFFFFFF;
    private volatile int sizeNoLyrics = 48;
    private volatile int sizeLyrics = 16;

    // Now Playing detection
    private volatile boolean npAppearance = false;
    private volatile boolean npNavigation = false;
    private volatile boolean smallText = false;

    // Should the bar be visible right now? (the overlay itself stays in place)
    private volatile boolean visibleWanted = true;
    private boolean shown = false;

    private final Handler main = new Handler(Looper.getMainLooper());

    // Used on the Android main thread only.
    private LinearLayout rootView;
    private LinearLayout chipView;
    private TextView textView;
    private Drawable cardBg;
    private Context appContext;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                update();
            } catch (Throwable t) {
                // Never let an error escape from here.
            }
            if (textView != null) {
                long now = System.currentTimeMillis();
                long delay = 60000 - (now % 60000) + 50;
                main.postDelayed(this, delay);
            }
        }
    };

    private final Runnable applyNow = new Runnable() {
        @Override public void run() {
            try {
                update();
            } catch (Throwable t) {
                // Nothing to do.
            }
        }
    };

    @Override
    public void start(PluginHost host, Map<String, Object> settings) throws Exception {
        this.host = host;
        applySettings(settings);
        subscribeSafely("screensaver.appearance");
        subscribeSafely("navigation.view");
        readInitial("getScreensaverAppearance");
        readInitial("getNavigationView");
        refresh();
    }

    @Override
    public void configure(Map<String, Object> settings) throws Exception {
        applySettings(settings);
        refresh();
    }

    @Override
    public void execute(String command, Map<String, Object> arguments) throws Exception {
        // No commands.
    }

    @Override
    public void onEvent(String event, Map<String, Object> payload) throws Exception {
        if ("ks.screensaver.appearance".equals(event)) {
            applyState("appearance", payload);
            refresh();
        } else if ("ks.navigation.view".equals(event)) {
            applyState("navigation", payload);
            refresh();
        }
    }

    @Override
    public void stop() throws Exception {
        main.removeCallbacks(tick);
        synchronized (this) {
            shown = false;
        }
    }

    private void subscribeSafely(String name) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.subscribe(name);
        } catch (Throwable t) {
            h.log("Could not subscribe to " + name + ": " + t);
        }
    }

    private void readInitial(final String command) {
        final PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand(command, Collections.<String, Object>emptyMap(),
                    new PluginHost.CommandCallback() {
                        @Override
                        public void onResult(boolean ok, Object data, String error) {
                            if (ok && data instanceof Map) {
                                String source = "getNavigationView".equals(command)
                                        ? "navigation" : "appearance";
                                applyState(source, (Map<?, ?>) data);
                                refresh();
                            }
                        }
                    });
        } catch (Throwable t) {
            h.log("Could not read " + command + ": " + t);
        }
    }

    private void applyState(String source, Map<?, ?> data) {
        if ("navigation".equals(source)) {
            npNavigation = "now_playing".equals(data.get("view"));
            Object panel = data.get("nowPlayingPanel");
            smallText = npNavigation
                    && ("lyrics".equals(panel) || "queue".equals(panel));
        } else {
            npAppearance = Boolean.TRUE.equals(data.get("nowPlaying"));
        }
    }

    private int readInt(Object value, int min, int max, int fallback) {
        if (value instanceof Number) {
            return Math.max(min, Math.min(max, ((Number) value).intValue()));
        }
        return fallback;
    }

    private int currentSize() {
        return smallText ? sizeLyrics : sizeNoLyrics;
    }

    private void applySettings(Map<String, Object> settings) {
        Object mode = settings.get("displayMode");
        onlyNowPlaying = mode == null || "Only during Now Playing".equals(mode);
        showTime = !Boolean.FALSE.equals(settings.get("showTime"));
        use24h = !Boolean.FALSE.equals(settings.get("use24h"));
        showDate = Boolean.TRUE.equals(settings.get("showDate"));
        dateFormat = String.valueOf(settings.get("dateFormat"));
        showBattery = !Boolean.FALSE.equals(settings.get("showBattery"));
        floating = Boolean.TRUE.equals(settings.get("floatingText"));
        try {
            textColor = Color.parseColor(String.valueOf(settings.get("textColor")));
        } catch (Throwable t) {
            textColor = 0xFFFFFFFF;
        }
        sizeNoLyrics = readInt(settings.get("sizeNoLyrics"), 12, 72, 48);
        sizeLyrics = readInt(settings.get("sizeLyrics"), 12, 72, 16);
    }

    private synchronized void refresh() {
        PluginHost h = host;
        if (h == null) return;
        visibleWanted = !onlyNowPlaying || npAppearance || npNavigation;
        if (!shown) {
            showBar(h);
            shown = true;
        }
        main.post(applyNow);
    }

    private void showBar(PluginHost h) {
        h.showOverlay(KEY,
                OverlaySpec.at(OverlaySpec.TOP).inset(0).onTop(true).touchable(false),
                new OverlayFactory() {
                    @Override
                    public View create(Context context, KsTheme theme) {
                        // The outer layout is transparent and only holds the distance from the top.
                        LinearLayout outer = new LinearLayout(context);
                        outer.setOrientation(LinearLayout.VERTICAL);
                        outer.setGravity(Gravity.CENTER_HORIZONTAL);

                        LinearLayout chip = new LinearLayout(context);
                        chip.setOrientation(LinearLayout.HORIZONTAL);
                        chip.setGravity(Gravity.CENTER);

                        TextView tv = new TextView(context);
                        theme.styleText(tv, currentSize(), 500, "onSurface");
                        chip.addView(tv);
                        outer.addView(chip, new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT));

                        cardBg = theme.card();
                        rootView = outer;
                        chipView = chip;
                        textView = tv;
                        appContext = context.getApplicationContext();

                        // Fill in the text BEFORE Kiosk Satellite measures the overlay.
                        try {
                            update();
                        } catch (Throwable t) {
                            // Nothing to do.
                        }

                        main.removeCallbacks(tick);
                        main.postDelayed(tick, 1000);
                        return outer;
                    }

                    @Override
                    public void onDestroy(View view) {
                        if (view == rootView) {
                            main.removeCallbacks(tick);
                            rootView = null;
                            chipView = null;
                            textView = null;
                        }
                    }
                });
    }

    private int dp(int value) {
        float density = appContext == null ? 1f
                : appContext.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    private void applyStyle(LinearLayout outer, LinearLayout chip, TextView tv) {
        boolean small = smallText;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, currentSize());
        tv.setTextColor(textColor);
        // Large text reserves extra space above the letters: drop it so the text can sit higher.
        tv.setIncludeFontPadding(small);
        outer.setPadding(0, dp(small ? TOP_OFFSET_SMALL : TOP_OFFSET_LARGE), 0, 0);
        if (floating) {
            chip.setBackground(null);
            chip.setPadding(dp(4), 0, dp(4), 0);
            tv.setShadowLayer(dp(3), 0f, dp(1), 0xB3000000);
        } else {
            chip.setBackground(cardBg);
            chip.setPadding(dp(20), 0, dp(20), 0);
            tv.setShadowLayer(0f, 0f, 0f, 0);
        }
    }

    private String datePattern() {
        String f = dateFormat;
        if (f.startsWith("Long with")) return "EEEE d MMMM yyyy";
        if (f.startsWith("Long")) return "EEEE d MMMM";
        if (f.startsWith("Numeric") && f.endsWith("short")) return "dd/MM";
        if (f.startsWith("Numeric")) return "dd/MM/yyyy";
        return "EEE d MMM";
    }

    private void appendSep(StringBuilder sb) {
        if (sb.length() > 0) sb.append(SEP);
    }

    private void update() {
        LinearLayout outer = rootView;
        LinearLayout chip = chipView;
        TextView tv = textView;
        if (outer == null || chip == null || tv == null) return;

        Date now = new Date();
        StringBuilder sb = new StringBuilder();
        if (showTime) {
            String pattern = use24h ? "HH:mm" : "h:mm a";
            sb.append(new SimpleDateFormat(pattern, Locale.getDefault()).format(now));
        }
        if (showDate) {
            appendSep(sb);
            sb.append(new SimpleDateFormat(datePattern(), Locale.getDefault()).format(now));
        }
        if (showBattery) {
            String b = batteryText();
            if (b.length() > 0) {
                appendSep(sb);
                sb.append(b);
            }
        }

        applyStyle(outer, chip, tv);
        tv.setText(sb.toString());
        boolean visible = visibleWanted && sb.length() > 0;
        outer.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        outer.requestLayout();
    }

    private String batteryText() {
        Intent i = appContext == null ? null
                : appContext.registerReceiver(null,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return "";
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        if (level == -1 || scale == 0) return "";
        int pct = level * 100 / scale;
        return pct + "%" + (charging ? " (charging)" : "");
    }
}
