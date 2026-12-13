// SPDX-License-Identifier: Apache-2.0
package io.github.mrgrlscz.cameraquickactions;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/** Shows up to four buttons over the camera views. Each one runs an action chosen in the settings. */
public class CameraQuickActionsPlugin implements KioskPlugin {
    private static final String KEY = "buttons";
    private static final int MAX_BUTTONS = 4;

    /** One row of the Buttons setting. */
    private static final class ButtonDef {
        final int index;
        final String label;
        final boolean hold;

        ButtonDef(int index, String label, boolean hold) {
            this.index = index;
            this.label = label;
            this.hold = hold;
        }
    }

    private volatile PluginHost host;
    private volatile List<ButtonDef> defs = Collections.<ButtonDef>emptyList();
    private volatile String position = "Top left";
    private volatile boolean vertical = false;
    private volatile boolean cameraView = false;

    private boolean shown = false;
    private String shownAnchor = null;

    private final Handler main = new Handler(Looper.getMainLooper());

    // Used on the Android main thread only.
    private LinearLayout rootView;
    private KsTheme theme;
    private Context viewContext;
    private List<ButtonDef> builtFor;
    private boolean builtVertical;

    private final Runnable applyNow = new Runnable() {
        @Override public void run() {
            try {
                rebuild();
            } catch (Throwable t) {
                // Never let an error escape from here.
            }
        }
    };

    @Override
    public void start(PluginHost host, Map<String, Object> settings) throws Exception {
        this.host = host;
        applySettings(settings);
        try {
            host.subscribe("navigation.view");
        } catch (Throwable t) {
            host.log("Could not subscribe to navigation.view: " + t);
        }
        readInitialView();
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
        if ("ks.navigation.view".equals(event)) {
            applyView(payload);
            refresh();
        }
    }

    @Override
    public void stop() throws Exception {
        main.removeCallbacksAndMessages(null);
        synchronized (this) {
            shown = false;
            shownAnchor = null;
        }
    }

    private void readInitialView() {
        final PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("getNavigationView", Collections.<String, Object>emptyMap(),
                    new PluginHost.CommandCallback() {
                        @Override
                        public void onResult(boolean ok, Object data, String error) {
                            if (ok && data instanceof Map) {
                                applyView((Map<?, ?>) data);
                                refresh();
                            }
                        }
                    });
        } catch (Throwable t) {
            h.log("Could not read getNavigationView: " + t);
        }
    }

    private void applyView(Map<?, ?> data) {
        Object view = data.get("view");
        String name = String.valueOf(view);
        cameraView = view != null && name.toLowerCase(Locale.ROOT).contains("camera");
        PluginHost h = host;
        if (h != null) {
            h.status("Current view: " + name + (cameraView ? " (camera)" : ""), false);
        }
    }

    private void applySettings(Map<String, Object> settings) {
        List<ButtonDef> out = new ArrayList<ButtonDef>();
        Object raw = settings.get("buttons");
        if (raw instanceof List) {
            List<?> rows = (List<?>) raw;
            for (int i = 0; i < rows.size() && out.size() < MAX_BUTTONS; i++) {
                Object row = rows.get(i);
                if (!(row instanceof Map)) continue;
                Map<?, ?> map = (Map<?, ?>) row;
                Object label = map.get("label");
                if (label == null) continue;
                String text = String.valueOf(label).trim();
                if (text.length() == 0) continue;
                out.add(new ButtonDef(i, text, Boolean.TRUE.equals(map.get("holdToRun"))));
            }
        }
        defs = out;

        Object pos = settings.get("position");
        position = pos == null ? "Top left" : String.valueOf(pos);
        vertical = "Vertical".equals(settings.get("orientation"));
    }

    private String anchorFor(String pos) {
        if ("Top right".equals(pos)) return OverlaySpec.TOP_RIGHT;
        if ("Bottom left".equals(pos)) return OverlaySpec.BOTTOM_LEFT;
        if ("Bottom right".equals(pos)) return OverlaySpec.BOTTOM_RIGHT;
        return OverlaySpec.TOP_LEFT;
    }

    private synchronized void refresh() {
        PluginHost h = host;
        if (h == null) return;
        String anchor = anchorFor(position);
        // The corner is fixed when the overlay is created, so a new corner replaces the overlay.
        if (!shown || !anchor.equals(shownAnchor)) {
            showBar(h, anchor);
            shown = true;
            shownAnchor = anchor;
        }
        main.post(applyNow);
    }

    private void showBar(PluginHost h, String anchor) {
        h.showOverlay(KEY,
                OverlaySpec.at(anchor)
                        .inset(12)
                        .layer(OverlaySpec.LAYER_VIEWS)
                        .closeOnBack(false),
                new OverlayFactory() {
                    @Override
                    public View create(Context context, KsTheme ksTheme) {
                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setVisibility(View.GONE);
                        rootView = row;
                        theme = ksTheme;
                        viewContext = context;
                        builtFor = null;
                        try {
                            rebuild();
                        } catch (Throwable t) {
                            // Nothing to do.
                        }
                        return row;
                    }

                    @Override
                    public void onDestroy(View view) {
                        if (view == rootView) {
                            rootView = null;
                            theme = null;
                            viewContext = null;
                            builtFor = null;
                        }
                    }
                });
    }

    private int dp(int value) {
        float density = viewContext == null ? 1f
                : viewContext.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /** Rebuilds the buttons when the setting or the orientation changed, then shows or hides the row. */
    private void rebuild() {
        LinearLayout root = rootView;
        KsTheme t = theme;
        Context ctx = viewContext;
        if (root == null || t == null || ctx == null) return;

        List<ButtonDef> list = defs;
        boolean vert = vertical;
        if (builtFor != list || builtVertical != vert) {
            root.removeAllViews();
            root.setOrientation(vert ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            for (ButtonDef def : list) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        vert ? LinearLayout.LayoutParams.MATCH_PARENT
                                : LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (vert) {
                    lp.bottomMargin = dp(8);
                } else {
                    lp.rightMargin = dp(8);
                }
                root.addView(makeButton(def, ctx, t), lp);
            }
            builtFor = list;
            builtVertical = vert;
        }
        boolean show = cameraView && !list.isEmpty();
        root.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private TextView makeButton(final ButtonDef def, Context ctx, KsTheme t) {
        final TextView tv = new TextView(ctx);
        t.styleText(tv, 16, 600, "onSurface");
        tv.setText(def.label);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(t.card());
        tv.setPadding(dp(16), dp(10), dp(16), dp(10));

        // Press feedback. Returning false lets the click and long click still happen.
        tv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    v.setAlpha(0.6f);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.setAlpha(1f);
                }
                return false;
            }
        });

        if (def.hold) {
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    flash(tv, def.label, "Hold");
                }
            });
            tv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    run(def, tv);
                    return true;
                }
            });
        } else {
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    run(def, tv);
                }
            });
        }
        return tv;
    }

    private void run(final ButtonDef def, final TextView tv) {
        final PluginHost h = host;
        if (h == null) return;
        try {
            h.runAction("buttons." + def.index + ".action", new PluginHost.CommandCallback() {
                @Override
                public void onResult(final boolean ok, Object data, final String error) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            flash(tv, def.label, ok ? "OK" : "Error");
                        }
                    });
                    if (!ok) {
                        h.status("Action failed: " + error, true);
                    }
                }
            });
        } catch (Throwable t) {
            h.log("Could not run the action: " + t);
            flash(tv, def.label, "Error");
        }
    }

    /** Shows a short message on a button, then puts its label back. */
    private void flash(final TextView tv, final String label, String message) {
        tv.setText(message);
        main.postDelayed(new Runnable() {
            @Override public void run() {
                tv.setText(label);
            }
        }, 1500);
    }
}
