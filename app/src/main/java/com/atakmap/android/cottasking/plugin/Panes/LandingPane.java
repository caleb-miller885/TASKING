package com.atakmap.android.cottasking.plugin.Panes;

import android.app.AlertDialog;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapTouchController;
import com.atakmap.android.maps.MapView;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;

/**
 * The main pane, the platforms: tick some (those with PIPELINE_CONTROL), then Start or Stop; tap a
 * row's preset to change it; each row says what matters about that platform now. White and grey;
 * colour is only a state: green running, amber paused or look at it, red stopped or wrong.
 */
final class LandingPane {

    private final Pane pane;

    private final Context ctx;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;
    private final ViewGroup platformsList;
    private final View tvNoPlatforms;
    private final TextView btnSelectAll, btnStart, btnStop;
    private final PaneTabs tabs;
    /** Made once per platform and updated in place, so a redraw never swallows a tap. */
    private final Map<Platform, Row> rows = new LinkedHashMap<>();

    LandingPane(Context pluginContext, MapView mv, TaskingServiceRegistry services,
            TaskingDataRegistry data, TaskingPaneRegistry registry) {
        this.ctx = pluginContext;
        this.mv = mv;
        this.services = services;
        this.data = data;

        View root = PluginLayoutInflater.inflate(ctx, R.layout.landing_pane, null);
        platformsList = root.findViewById(R.id.platforms);
        platformsList.setSaveFromParentEnabled(false);   // rows share view ids
        tvNoPlatforms = root.findViewById(R.id.tv_no_platforms);
        btnSelectAll = root.findViewById(R.id.btn_select_all);
        btnSelectAll.setOnClickListener(v -> selectAll());
        btnStart = root.findViewById(R.id.btn_start);
        btnStart.setOnClickListener(v -> send(true));
        btnStop = root.findViewById(R.id.btn_stop);
        btnStop.setOnClickListener(v -> send(false));

        tabs = new PaneTabs(root, registry, false);

        pane = new PaneBuilder(root)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4D)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.6D)
                .setMetaValue(Pane.RETAIN, true)   // stays open under another pane
                .build();
    }

    Pane getPane() {
        return pane;
    }

    /** Redraws everything. */
    void refresh() {
        for (Platform p : data.all()) {
            Row row = rows.get(p);
            if (row == null) rows.put(p, row = new Row(p));
            row.show();
        }
        tvNoPlatforms.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        showActions();
        tabs.showCounts(rows.size(), services.spotreps().size());
    }

    /** The buttons say how many platforms they will task. */
    private void showActions() {
        int n = ticked();
        int tickable = tickable();
        btnSelectAll.setText(n > 0 && n == tickable ? "Clear all" : "Select all");
        btnSelectAll.setVisibility(tickable == 0 ? View.INVISIBLE : View.VISIBLE);
        btnStart.setText(n == 0 ? "Start" : "Start " + n);
        btnStart.setEnabled(n > 0);
        btnStop.setText(n == 0 ? "Stop" : "Stop " + n);
        btnStop.setEnabled(n > 0);
    }

    private int ticked() {
        int n = 0;
        for (Row r : rows.values()) if (r.box.isChecked()) n++;
        return n;
    }

    private int tickable() {
        int n = 0;
        for (Row r : rows.values()) if (r.pipelineControl()) n++;
        return n;
    }

    private void selectAll() {
        boolean tick = ticked() < tickable();
        for (Row r : rows.values()) r.box.setChecked(tick && r.pipelineControl());
        showActions();
    }

    /** @param start Start, else Stop */
    private void send(boolean start) {
        for (Row r : rows.values())
            if (r.box.isChecked()) services.tracker.sendPipeline(start, r.platform, TaskingPreferenceFragment.route());
        refresh();
    }

    /** Pick a preset, then Apply: nothing is sent until then, and only for a different one. */
    private void choosePreset(Platform p) {
        String[] names = new String[p.presets.size()];
        int active = -1;
        for (int i = 0; i < names.length; i++) {
            Platform.Preset preset = p.presets.get(i);
            names[i] = preset.name;
            if (preset.uid.equals(p.activePresetUid)) active = i;
        }
        int current = active;
        int[] picked = { active };
        AlertDialog dialog = new AlertDialog.Builder(mv.getContext())
                .setTitle("Preset for " + p.callsign)
                .setSingleChoiceItems(names, active, (d, which) -> {
                    picked[0] = which;
                    ((AlertDialog) d).getButton(AlertDialog.BUTTON_POSITIVE)
                            .setEnabled(which != current);
                })
                .setPositiveButton("Apply", (d, which) -> {
                    services.tracker.setPreset(p, p.presets.get(picked[0]), TaskingPreferenceFragment.route());
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);   // until another is picked
    }

    /** One platform. */
    private final class Row {
        final Platform platform;
        final CheckBox box;
        private final TextView title, link, battery, preset, pipeline, task;
        private final ImageView locate;

        Row(Platform platform) {
            this.platform = platform;
            View v = PluginLayoutInflater.inflate(ctx, R.layout.row_platform, null);
            box = v.findViewById(R.id.row_select);
            title = v.findViewById(R.id.row_title);
            battery = v.findViewById(R.id.row_battery);
            link = v.findViewById(R.id.row_link);
            preset = v.findViewById(R.id.row_preset);
            pipeline = v.findViewById(R.id.row_pipeline);
            task = v.findViewById(R.id.row_task);
            locate = v.findViewById(R.id.row_locate);
            // ATAK's own tick box and pan-to button
            Context atak = mv.getContext();
            box.setButtonDrawable(atak.getDrawable(com.atakmap.app.R.drawable.btn_check));
            locate.setImageDrawable(atak.getDrawable(com.atakmap.app.R.drawable.panto_button));
            v.setOnClickListener(x -> {
                if (!pipelineControl()) return;
                box.toggle();
                showActions();
            });
            preset.setOnClickListener(x -> choosePreset(platform));
            locate.setOnClickListener(x -> {
                MapItem marker = services.marker(platform);
                if (marker != null) MapTouchController.goTo(marker, false);
            });
            platformsList.addView(v);
        }

        /** It takes start/stop, so it can be ticked. */
        boolean pipelineControl() {
            return platform.capabilities.contains(Platform.Capability.PIPELINE_CONTROL);
        }

        void show() {
            Platform p = platform;
            title.setText(p.callsign);

            if (!pipelineControl()) box.setChecked(false);
            box.setVisibility(pipelineControl() ? View.VISIBLE : View.INVISIBLE);

            Platform.Connection c = services.connection(p);
            boolean lost = c == Platform.Connection.DISCONNECTED;
            float heard = lost ? 0.7f : 1f;   // only what it last told us

            showBattery(services.battery(p), heard);
            showLink(c);
            showPreset();
            showPipeline(heard);

            boolean here = services.marker(p) != null;
            locate.setEnabled(here);
            locate.setAlpha(here ? 1f : 0.3f);

            showTask();
        }

        private void showLink(Platform.Connection c) {
            switch (c) {
                case CONNECTED: show(link, "Connected", R.color.text_secondary); break;
                case STALE: show(link, "Stale", R.color.state_warn); break;
                default: show(link, "Lost", R.color.state_bad);
            }
        }

        /** The traffic light: green running, amber paused, red stopped. */
        private void showPipeline(float alpha) {
            switch (platform.pipelineStatus) {
                case RUNNING: show(pipeline, "Running", R.color.state_good); break;
                case PAUSED: show(pipeline, "Paused", R.color.state_warn); break;
                default: show(pipeline, "Stopped", R.color.state_bad);
            }
            pipeline.setAlpha(alpha);
        }

        private void show(TextView v, String text, int color) {
            v.setText(text);
            v.setTextColor(ctx.getColor(color));
        }

        /**
         * Our last task while it is under way or if it went wrong, else the platform's active task;
         * hidden if neither. The state comes first, so it is never the part cut off.
         */
        private void showTask() {
            Platform p = platform;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (p.taskState != null && (p.taskState.bad() || p.taskState.underWay())) {
                append(sb, words(p.taskState), p.taskState.bad() ? R.color.state_bad : R.color.white);
                sb.append(": ").append(p.command);
                if (!p.failReason.isEmpty()) sb.append(", ").append(p.failReason);
            } else {
                if (!p.taskStatus.isEmpty()) {
                    String t = p.taskStatus.toLowerCase(Locale.US);
                    boolean bad = t.contains("fail") || t.contains("error") || t.contains("abort");
                    append(sb, capital(p.taskStatus), bad ? R.color.state_bad : R.color.white);
                    if (!p.taskName.isEmpty()) sb.append(": ");
                }
                sb.append(p.taskName);
            }
            task.setText(sb);
            task.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
        }

        private String capital(String s) {
            return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
        }

        /** "Completed failed" */
        private String words(Enum<?> e) {
            return capital(e.name().replace('_', ' ').toLowerCase(Locale.US));
        }

        private void append(SpannableStringBuilder sb, String text, int color) {
            int start = sb.length();
            sb.append(text);
            sb.setSpan(new ForegroundColorSpan(ctx.getColor(color)), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        /** "85%": grey, amber when low, red when nearly out; hidden if it doesn't send one. */
        private void showBattery(int pct, float alpha) {
            battery.setVisibility(pct < 0 ? View.GONE : View.VISIBLE);
            battery.setText("Battery " + pct + "%");
            battery.setTextColor(ctx.getColor(pct <= 20 ? R.color.state_bad
                    : pct <= 40 ? R.color.state_warn : R.color.text_secondary));
            battery.setAlpha(alpha);
        }

        /** The active preset; tap to change. Hidden if it has none, held while a task is out. */
        private void showPreset() {
            Platform p = platform;
            preset.setVisibility(p.presets.isEmpty() ? View.GONE : View.VISIBLE);
            String name = p.activePresetName;
            if (name.isEmpty())
                for (Platform.Preset x : p.presets) if (x.uid.equals(p.activePresetUid)) name = x.name;
            preset.setText("Preset: " + (name.isEmpty() ? "none" : name));
            // one task in hand per platform: a preset change would replace one still being resent
            preset.setEnabled(p.taskState != Platform.TaskState.REQUESTED);
        }
    }
}
