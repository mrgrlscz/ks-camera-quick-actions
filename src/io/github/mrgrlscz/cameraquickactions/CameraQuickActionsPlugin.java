// SPDX-License-Identifier: Apache-2.0
package io.github.mrgrlscz.cameraquickactions;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/** Shows up to four round buttons over the camera views. Each one runs an action chosen in the settings. */
public class CameraQuickActionsPlugin implements KioskPlugin {
    private static final String KEY = "buttons";
    private static final String ENTITY_PREFIX = "ks.ha.entity.";
    private static final int MAX_BUTTONS = 4;
    private static final int DEFAULT_SIZE_DP = 60;
    private static final float ICON_PADDING_RATIO = 0.2f;
    private static final int GAP_DP = 12;
    private static final int EDGE_DP = 12;
    private static final long FLASH_MS = 1000;
    private static final Set<String> ACTIVE_STATES = new HashSet<String>(Arrays.asList(
            "on", "open", "opening", "unlocked", "unlocking", "playing", "home", "active"));

    /** One line of "Colors by state": the states it covers and the color for them. */
    private static final class StateRule {
        final Set<String> states;
        final int color;

        StateRule(Set<String> states, int color) {
            this.states = states;
            this.color = color;
        }
    }

    /** One row of the Buttons setting. */
    private static final class ButtonDef {
        final int index;
        final String label;
        final String entity;
        final String icon;
        final boolean hold;
        final boolean hasDefault;
        final int defaultColor;
        final List<StateRule> rules;

        ButtonDef(int index, String label, String entity, String icon, boolean hold,
                  boolean hasDefault, int defaultColor, List<StateRule> rules) {
            this.index = index;
            this.label = label;
            this.entity = entity;
            this.icon = icon;
            this.hold = hold;
            this.hasDefault = hasDefault;
            this.defaultColor = defaultColor;
            this.rules = rules;
        }

        /** The name to show in messages: the button's name, else its entity, else its number. */
        String displayName() {
            if (label.length() > 0) return label;
            if (entity.length() > 0) return entity;
            return "Button " + (index + 1);
        }
    }

    /** What the plugin knows about a followed entity. */
    private static final class EntityInfo {
        final String state;
        final String icon;
        final String deviceClass;

        EntityInfo(String state, String icon, String deviceClass) {
            this.state = state;
            this.icon = icon;
            this.deviceClass = deviceClass;
        }
    }

    /** A button on screen. */
    private static final class Holder {
        final ButtonDef def;
        final ImageView view;
        // Until this time, the green or red feedback stays and nothing repaints the button.
        long flashUntil;

        Holder(ButtonDef def, ImageView view) {
            this.def = def;
            this.view = view;
        }
    }

    private volatile PluginHost host;
    private volatile List<ButtonDef> defs = Collections.<ButtonDef>emptyList();
    private volatile String position = "Top left";
    private volatile boolean vertical = false;
    private volatile int buttonSize = DEFAULT_SIZE_DP;
    private volatile boolean cameraView = false;
    private volatile String viewName = "?";
    private volatile String debugInfo = "";

    private final Map<String, EntityInfo> entities = new ConcurrentHashMap<String, EntityInfo>();
    private final Set<String> subscribed = new HashSet<String>();
    private boolean shown = false;
    private String shownAnchor = null;

    private final Handler main = new Handler(Looper.getMainLooper());

    // Used on the Android main thread only.
    private LinearLayout rootView;
    private KsTheme theme;
    private Context viewContext;
    private List<ButtonDef> builtFor;
    private boolean builtVertical;
    private int builtSize;
    private final List<Holder> holders = new ArrayList<Holder>();

    private final Runnable applyNow = new Runnable() {
        @Override public void run() {
            try {
                rebuild();
            } catch (Throwable t) {
                reportError("update", t);
            }
        }
    };

    @Override
    public void start(PluginHost host, Map<String, Object> settings) throws Exception {
        this.host = host;
        applySettings(settings);
        subscribeSafely("navigation.view");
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
        } else if (event != null && event.startsWith(ENTITY_PREFIX)) {
            applyEntity(event.substring(ENTITY_PREFIX.length()), payload);
        }
    }

    @Override
    public void stop() throws Exception {
        main.removeCallbacksAndMessages(null);
        synchronized (this) {
            shown = false;
            shownAnchor = null;
            subscribed.clear();
        }
        entities.clear();
    }

    private boolean subscribeSafely(String name) {
        PluginHost h = host;
        if (h == null) return false;
        try {
            h.subscribe(name);
            return true;
        } catch (Throwable t) {
            h.log("Could not subscribe to " + name + ": " + t);
            return false;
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

    /** The one line of status: the current view, then what the plugin saw of its own buttons. */
    private void pushStatus() {
        PluginHost h = host;
        if (h == null) return;
        String text = "Current view: " + viewName + (cameraView ? " (camera)" : "");
        if (debugInfo.length() > 0) text = text + " | " + debugInfo;
        try {
            h.status(text, debugInfo.startsWith("error"));
        } catch (Throwable t) {
            // Nothing to do.
        }
    }

    private void reportError(String where, Throwable t) {
        debugInfo = "error in " + where + ": " + t;
        PluginHost h = host;
        if (h != null) {
            h.log("Error in " + where + ": " + t);
        }
        pushStatus();
    }

    private void applyView(Map<?, ?> data) {
        Object view = data.get("view");
        viewName = String.valueOf(view);
        cameraView = view != null && viewName.toLowerCase(Locale.ROOT).contains("camera");
        pushStatus();
    }

    private void applyEntity(String entityId, Map<String, Object> payload) {
        Object st = payload.get("state");
        String state = st == null ? "" : String.valueOf(st);
        String icon = "";
        String deviceClass = "";
        Object attrs = payload.get("attributes");
        if (attrs instanceof Map) {
            Map<?, ?> a = (Map<?, ?>) attrs;
            Object i = a.get("icon");
            if (i != null) icon = String.valueOf(i);
            Object d = a.get("device_class");
            if (d != null) deviceClass = String.valueOf(d);
        }
        entities.put(entityId, new EntityInfo(state, icon, deviceClass));
        main.post(applyNow);
    }

    /** A color setting as an ARGB number, or null when it is missing or not a color. */
    private Integer parseColor(Object value) {
        if (value == null) return null;
        try {
            return Color.parseColor(String.valueOf(value).trim());
        } catch (Throwable t) {
            return null;
        }
    }

    private List<StateRule> parseRules(Object raw) {
        List<StateRule> out = new ArrayList<StateRule>();
        if (!(raw instanceof List)) return out;
        for (Object row : (List<?>) raw) {
            if (!(row instanceof Map)) continue;
            Map<?, ?> map = (Map<?, ?>) row;
            Object stateText = map.get("state");
            Integer color = parseColor(map.get("color"));
            if (stateText == null || color == null) continue;
            Set<String> states = new HashSet<String>();
            for (String part : String.valueOf(stateText).split(",")) {
                String s = part.trim().toLowerCase(Locale.ROOT);
                if (s.length() > 0) states.add(s);
            }
            if (!states.isEmpty()) out.add(new StateRule(states, color));
        }
        return out;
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
                Object entity = map.get("entity");
                Object icon = map.get("icon");
                Integer defaultColor = parseColor(map.get("defaultColor"));
                boolean hasDefault = Boolean.TRUE.equals(map.get("useDefaultColor"))
                        && defaultColor != null;
                out.add(new ButtonDef(i,
                        label == null ? "" : String.valueOf(label).trim(),
                        entity == null ? "" : String.valueOf(entity).trim(),
                        icon == null ? "" : String.valueOf(icon).trim(),
                        Boolean.TRUE.equals(map.get("holdToRun")),
                        hasDefault,
                        defaultColor == null ? 0 : defaultColor,
                        parseRules(map.get("stateColors"))));
            }
        }
        defs = out;

        Object pos = settings.get("position");
        position = pos == null ? "Top left" : String.valueOf(pos);
        vertical = "Vertical".equals(settings.get("orientation"));
        Object size = settings.get("buttonSize");
        buttonSize = size instanceof Number
                ? Math.max(40, Math.min(120, ((Number) size).intValue()))
                : DEFAULT_SIZE_DP;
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

        // Follow the entities of the buttons, and stop following the ones that are gone.
        Set<String> wanted = new HashSet<String>();
        for (ButtonDef def : defs) {
            if (def.entity.length() > 0) wanted.add(def.entity);
        }
        for (String id : wanted) {
            if (!subscribed.contains(id) && subscribeSafely("ha.entity." + id)) {
                subscribed.add(id);
            }
        }
        for (String id : new ArrayList<String>(subscribed)) {
            if (!wanted.contains(id)) {
                try {
                    h.unsubscribe("ha.entity." + id);
                } catch (Throwable t) {
                    // Nothing to do.
                }
                subscribed.remove(id);
                entities.remove(id);
            }
        }

        // The overlay only exists while a camera view shows, so it cannot catch touches elsewhere.
        boolean want = cameraView && !defs.isEmpty();
        String anchor = anchorFor(position);
        if (want) {
            if (!shown || !anchor.equals(shownAnchor)) {
                showBar(h, anchor);
                shown = true;
                shownAnchor = anchor;
            }
        } else if (shown) {
            try {
                h.hideOverlay(KEY);
            } catch (Throwable t) {
                h.log("Could not hide the overlay: " + t);
            }
            shown = false;
            shownAnchor = null;
            debugInfo = "";
        }
        main.post(applyNow);
    }

    private void showBar(PluginHost h, String anchor) {
        h.showOverlay(KEY,
                OverlaySpec.at(anchor)
                        .inset(EDGE_DP)
                        .layer(OverlaySpec.LAYER_VIEWS)
                        .closeOnBack(false),
                new OverlayFactory() {
                    @Override
                    public View create(Context context, KsTheme ksTheme) {
                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        rootView = row;
                        theme = ksTheme;
                        viewContext = context;
                        builtFor = null;
                        try {
                            rebuild();
                        } catch (Throwable t) {
                            reportError("create", t);
                        }
                        // Build the buttons again a moment later, and report what was measured.
                        scheduleNudge(row, 300);
                        scheduleNudge(row, 1500);
                        return row;
                    }

                    @Override
                    public void onDestroy(View view) {
                        if (view == rootView) {
                            rootView = null;
                            theme = null;
                            viewContext = null;
                            builtFor = null;
                            holders.clear();
                        }
                    }
                });
    }

    private void scheduleNudge(final LinearLayout created, long delayMs) {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (created != rootView) return;
                try {
                    builtFor = null;
                    rebuild();
                } catch (Throwable t) {
                    reportError("nudge", t);
                    return;
                }
                created.post(new Runnable() {
                    @Override public void run() {
                        if (created != rootView) return;
                        debugInfo = "overlay " + created.getWidth() + "x" + created.getHeight()
                                + ", vis=" + created.getVisibility()
                                + ", buttons=" + holders.size();
                        pushStatus();
                    }
                });
            }
        }, delayMs);
    }

    private int dp(int value) {
        float density = viewContext == null ? 1f
                : viewContext.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /** A theme color, or the fallback role when this Kiosk Satellite does not know the first one. */
    private int color(String role, String fallback) {
        KsTheme t = theme;
        try {
            return t.color(role);
        } catch (Throwable e) {
            return t.color(fallback);
        }
    }

    /** White on a dark background, near black on a light one. */
    private int contrast(int background) {
        double luminance = (0.299 * Color.red(background)
                + 0.587 * Color.green(background)
                + 0.114 * Color.blue(background)) / 255.0;
        return luminance > 0.6 ? 0xFF1B1B1F : 0xFFFFFFFF;
    }

    /** Rebuilds the buttons when the setting, the size or the orientation changed, then refreshes them. */
    private void rebuild() {
        LinearLayout root = rootView;
        KsTheme t = theme;
        Context ctx = viewContext;
        if (root == null || t == null || ctx == null) return;

        List<ButtonDef> list = defs;
        boolean vert = vertical;
        int size = buttonSize;
        if (builtFor != list || builtVertical != vert || builtSize != size) {
            root.removeAllViews();
            holders.clear();
            root.setOrientation(vert ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            for (ButtonDef def : list) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
                if (vert) {
                    lp.bottomMargin = dp(GAP_DP);
                } else {
                    lp.rightMargin = dp(GAP_DP);
                }
                root.addView(makeButton(def, ctx, size), lp);
            }
            builtFor = list;
            builtVertical = vert;
            builtSize = size;
        }
        updateVisuals();
        boolean show = cameraView && !list.isEmpty();
        root.setVisibility(show ? View.VISIBLE : View.GONE);
        root.requestLayout();
    }

    private boolean isActive(EntityInfo info) {
        return info != null && ACTIVE_STATES.contains(info.state);
    }

    /** Colors and icons of every button, from the state of its entity. */
    private void updateVisuals() {
        if (theme == null) return;
        long now = SystemClock.uptimeMillis();
        for (Holder holder : holders) {
            // Leave a button alone while its green or red feedback is showing.
            if (holder.flashUntil > now) continue;

            ButtonDef def = holder.def;
            EntityInfo info = def.entity.length() > 0 ? entities.get(def.entity) : null;
            boolean active = isActive(info);
            String state = info == null ? null : info.state.trim().toLowerCase(Locale.ROOT);

            // A state color first, then the default color, then the theme colors.
            Integer custom = null;
            boolean matched = false;
            if (state != null) {
                for (StateRule rule : def.rules) {
                    if (rule.states.contains(state)) {
                        custom = rule.color;
                        matched = true;
                        break;
                    }
                }
            }
            if (custom == null && def.hasDefault) custom = def.defaultColor;

            int background;
            int foreground;
            if (custom != null) {
                background = custom;
                foreground = contrast(background);
            } else if (active) {
                background = color("primary", "surface");
                foreground = color("onPrimary", "onSurface");
            } else {
                background = color("surfaceContainerHigh", "surface");
                foreground = color("onSurface", "onSurface");
            }

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(background);
            holder.view.setBackground(circle);
            holder.view.setImageDrawable(pickIcon(def, info, active, foreground));

            boolean dim = info != null && "unavailable".equals(info.state) && !matched;
            holder.view.setAlpha(dim ? 0.4f : 1f);
        }
    }

    private Drawable pickIcon(ButtonDef def, EntityInfo info, boolean active, int tint) {
        List<String> candidates = new ArrayList<String>();
        if (def.icon.length() > 0) candidates.add(def.icon);
        if (info != null && info.icon.startsWith("mdi:")) candidates.add(info.icon);
        String domain = def.entity.indexOf('.') > 0
                ? def.entity.substring(0, def.entity.indexOf('.')) : "";
        candidates.add(defaultIcon(domain, info, active));
        candidates.add("mdi:gesture-tap-button");
        for (String name : candidates) {
            try {
                Drawable d = theme.icon(name, "onSurface");
                if (d != null) {
                    d.setTint(tint);
                    return d;
                }
            } catch (Throwable e) {
                // Try the next one.
            }
        }
        return null;
    }

    private String defaultIcon(String domain, EntityInfo info, boolean active) {
        String deviceClass = info == null ? "" : info.deviceClass;
        if ("lock".equals(domain)) return active ? "mdi:lock-open-variant" : "mdi:lock";
        if ("light".equals(domain)) return active ? "mdi:lightbulb-on" : "mdi:lightbulb-outline";
        if ("switch".equals(domain) || "input_boolean".equals(domain)) {
            return active ? "mdi:toggle-switch" : "mdi:toggle-switch-off";
        }
        if ("cover".equals(domain)) {
            if ("garage".equals(deviceClass)) return active ? "mdi:garage-open" : "mdi:garage";
            if ("gate".equals(deviceClass)) return active ? "mdi:gate-open" : "mdi:gate";
            if ("door".equals(deviceClass)) return active ? "mdi:door-open" : "mdi:door-closed";
            if ("window".equals(deviceClass)) return active ? "mdi:window-open" : "mdi:window-closed";
            return active ? "mdi:window-shutter-open" : "mdi:window-shutter";
        }
        if ("script".equals(domain)) return "mdi:script-text-play";
        if ("scene".equals(domain)) return "mdi:palette";
        if ("automation".equals(domain)) return "mdi:robot";
        if ("fan".equals(domain)) return "mdi:fan";
        return "mdi:gesture-tap-button";
    }

    private ImageView makeButton(final ButtonDef def, Context ctx, int size) {
        final ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(Math.round(size * ICON_PADDING_RATIO));
        iv.setPadding(pad, pad, pad, pad);
        final Holder holder = new Holder(def, iv);
        holders.add(holder);

        // Press feedback. Returning false lets the click and long click still happen.
        iv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    v.setScaleX(0.92f);
                    v.setScaleY(0.92f);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                }
                return false;
            }
        });

        if (def.hold) {
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pulse(v);
                }
            });
            iv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    run(holder);
                    return true;
                }
            });
        } else {
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    run(holder);
                }
            });
        }
        return iv;
    }

    /** A small bounce, to say that this button has to be held. */
    private void pulse(final View v) {
        v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).withEndAction(new Runnable() {
            @Override public void run() {
                v.animate().scaleX(1f).scaleY(1f).setDuration(120);
            }
        });
    }

    private void run(final Holder holder) {
        final PluginHost h = host;
        if (h == null) return;
        try {
            h.runAction("buttons." + holder.def.index + ".action", new PluginHost.CommandCallback() {
                @Override
                public void onResult(final boolean ok, Object data, final String error) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            flash(holder, ok);
                        }
                    });
                    if (!ok) {
                        h.status("Action failed (" + holder.def.displayName() + "): " + error, true);
                    }
                }
            });
        } catch (Throwable t) {
            h.log("Could not run the action of " + holder.def.displayName() + ": " + t);
            flash(holder, false);
        }
    }

    /** Colors a button green or red for one second, then puts its normal look back. */
    private void flash(Holder holder, boolean ok) {
        if (theme == null) return;
        holder.flashUntil = SystemClock.uptimeMillis() + FLASH_MS;
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(ok ? color("success", "primary") : color("error", "outline"));
        holder.view.setBackground(circle);
        main.postDelayed(applyNow, FLASH_MS + 50);
    }
}
