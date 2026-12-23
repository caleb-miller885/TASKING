package com.atakmap.android.cottasking.plugin.Panes;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapTouchController;
import com.atakmap.android.maps.MapView;
import com.atakmap.commoncommo.CoTSendMethod;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;

/**
 * Two tabs. Platforms: tick platforms (those with PIPELINE_CONTROL), then Start or Stop; tap a
 * row's preset to change it; each row says what matters about that platform now. Spotreps:
 * {@link SpotrepsTab}.
 */
final class TaskingPane {

    /** Auto is Commo's choice: mesh if it heard the platform directly lately, else the server. */
    private static final String[] ROUTE_NAMES = { "Auto", "Mesh", "TAK Server" };
    private static final CoTSendMethod[] ROUTES = {
            CoTSendMethod.ANY, CoTSendMethod.POINT_TO_POINT, CoTSendMethod.TAK_SERVER };

    final Pane pane;

    private final Context ctx;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;
    private final ViewGroup platformsList;
    private final View tvNoPlatforms, tabPlatforms, tabSpotreps;
    private final TextView btnPlatforms, btnSpotreps, btnSelectAll, btnRoute, btnStart, btnStop;
    private final SpotrepsTab spotrepsTab;
    /** Made once per platform and updated in place, so a redraw never swallows a tap. */
    private final Map<Platform, Row> rows = new LinkedHashMap<>();
    /** Index into {@link #ROUTES}. */
    private int route;

    TaskingPane(Context pluginContext, MapView mv, TaskingServiceRegistry services,
            TaskingDataRegistry data) {
        this.ctx = pluginContext;
        this.mv = mv;
        this.services = services;
        this.data = data;

        View root = PluginLayoutInflater.inflate(ctx, R.layout.tasking_pane, null);
        platformsList = root.findViewById(R.id.platforms);
        platformsList.setSaveFromParentEnabled(false);   // rows share view ids
        tvNoPlatforms = root.findViewById(R.id.tv_no_platforms);
        btnSelectAll = root.findViewById(R.id.btn_select_all);
        btnSelectAll.setOnClickListener(v -> selectAll());
        btnRoute = root.findViewById(R.id.btn_route);
        btnRoute.setOnClickListener(v -> chooseRoute());
        btnStart = root.findViewById(R.id.btn_start);
        btnStart.setOnClickListener(v -> send(true));
        btnStop = root.findViewById(R.id.btn_stop);
        btnStop.setOnClickListener(v -> send(false));

        tabPlatforms = root.findViewById(R.id.tab_platforms);
        tabSpotreps = root.findViewById(R.id.tab_spotreps);
        spotrepsTab = new SpotrepsTab(ctx, data, root.findViewById(R.id.spotreps),
                root.findViewById(R.id.tv_no_spotreps));
        btnPlatforms = root.findViewById(R.id.tab_btn_platforms);
        btnPlatforms.setOnClickListener(v -> showTab(false));
        btnSpotreps = root.findViewById(R.id.tab_btn_spotreps);
        btnSpotreps.setOnClickListener(v -> showTab(true));
        showTab(false);

        pane = new PaneBuilder(root)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4D)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.6D)
                .setMetaValue(Pane.RETAIN, true)   // stays open under another pane
                .build();
    }

    private void showTab(boolean spotreps) {
        tabPlatforms.setVisibility(spotreps ? View.GONE : View.VISIBLE);
        tabSpotreps.setVisibility(spotreps ? View.VISIBLE : View.GONE);
        btnPlatforms.setSelected(!spotreps);
        btnSpotreps.setSelected(spotreps);
        refresh();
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

        List<MapItem> spots = services.spotreps();
        spotrepsTab.show(spots);
        btnPlatforms.setText("Platforms  " + rows.size());
        btnSpotreps.setText("Spotreps  " + spots.size());
    }

    /** The buttons say how many platforms they will task, and by which route. */
    private void showActions() {
        int n = ticked();
        int tickable = tickable();
        btnSelectAll.setText(n > 0 && n == tickable ? "Clear all" : "Select all");
        btnSelectAll.setVisibility(tickable == 0 ? View.INVISIBLE : View.VISIBLE);
        btnRoute.setText("Route: " + ROUTE_NAMES[route]);
        btnStart.setText(n == 0 ? "START" : "START  " + n);
        btnStart.setEnabled(n > 0);
        btnStop.setText(n == 0 ? "STOP" : "STOP  " + n);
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

    private void chooseRoute() {
        new AlertDialog.Builder(mv.getContext())
                .setTitle("Send tasks by")
                .setSingleChoiceItems(ROUTE_NAMES, route, (dialog, which) -> {
                    route = which;
                    showActions();
                    dialog.dismiss();
                })
                .show();
    }

    /** @param start Start, else Stop */
    private void send(boolean start) {
        for (Row r : rows.values())
            if (r.box.isChecked()) services.tracker.sendPipeline(start, r.platform, ROUTES[route]);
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
                    services.tracker.setPreset(p, p.presets.get(picked[0]), ROUTES[route]);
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
        private final TextView title, battery, task, detail, preset, pipeline;
        private final View locate;

        Row(Platform platform) {
            this.platform = platform;
            View v = PluginLayoutInflater.inflate(ctx, R.layout.row_platform, null);
            box = v.findViewById(R.id.row_select);
            title = v.findViewById(R.id.row_title);
            battery = v.findViewById(R.id.row_battery);
            task = v.findViewById(R.id.row_task);
            detail = v.findViewById(R.id.row_detail);
            preset = v.findViewById(R.id.row_preset);
            pipeline = v.findViewById(R.id.row_pipeline);
            locate = v.findViewById(R.id.row_locate);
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
            float heard = lost ? 0.35f : 1f;   // only what it last told us

            pipeline.setText(p.pipelineStatus.name());
            pipeline.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(
                    p.pipelineStatus == Platform.PipelineStatus.RUNNING ? R.color.state_good
                            : p.pipelineStatus == Platform.PipelineStatus.PAUSED ? R.color.state_warn
                            : R.color.state_idle)));
            pipeline.setAlpha(heard);

            showBattery(services.battery(p), heard);

            task.setText(activeTask());
            task.setAlpha(heard);

            showPreset();

            boolean here = services.marker(p) != null;
            locate.setEnabled(here);
            locate.setAlpha(here ? 1f : 0.3f);

            // the link first, because nothing else is current without it; then our task
            SpannableStringBuilder sb = new SpannableStringBuilder();
            if (c != Platform.Connection.CONNECTED)
                append(sb, lost ? "Link lost" : "Link stale", lost ? R.color.state_bad : R.color.state_warn);
            if (p.taskState != null) {
                if (sb.length() > 0) append(sb, "  ·  ", R.color.text_secondary);
                append(sb, p.command + "  ", R.color.white);
                append(sb, p.taskState.name().replace('_', ' '), stateColor(p.taskState));
                if (!p.failReason.isEmpty())
                    append(sb, ": " + p.failReason, R.color.text_secondary);
            }
            detail.setText(sb);
            detail.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
        }

        private int stateColor(Platform.TaskState s) {
            if (s.bad()) return R.color.state_bad;
            return s == Platform.TaskState.COMPLETED_SUCCESS ? R.color.state_good : R.color.accent;
        }

        private void append(SpannableStringBuilder sb, String text, int color) {
            int start = sb.length();
            sb.append(text);
            sb.setSpan(new ForegroundColorSpan(ctx.getColor(color)), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

        /** "Battery: 85%", green / amber / red; hidden if it doesn't send one. */
        private void showBattery(int pct, float alpha) {
            battery.setVisibility(pct < 0 ? View.GONE : View.VISIBLE);
            if (pct < 0) return;
            battery.setText("Battery: " + pct + "%");
            battery.setTextColor(ctx.getColor(pct <= 20 ? R.color.state_bad
                    : pct <= 40 ? R.color.state_warn : R.color.state_good));
            battery.setAlpha(alpha);
        }

        /** "Survey north · executing", the status coloured; or "No active task". */
        private CharSequence activeTask() {
            Platform p = platform;
            if (p.taskName.isEmpty() && p.taskStatus.isEmpty()) {
                SpannableStringBuilder none = new SpannableStringBuilder("No active task");
                none.setSpan(new ForegroundColorSpan(ctx.getColor(R.color.text_secondary)), 0,
                        none.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                return none;
            }
            SpannableStringBuilder sb = new SpannableStringBuilder(
                    p.taskName.isEmpty() ? "Task" : p.taskName);
            if (!p.taskStatus.isEmpty()) {
                sb.append("  ·  ");
                int start = sb.length();
                sb.append(p.taskStatus);
                String s = p.taskStatus.toLowerCase();
                boolean bad = s.contains("fail") || s.contains("error") || s.contains("abort");
                sb.setSpan(new ForegroundColorSpan(ctx.getColor(
                                bad ? R.color.state_bad : R.color.text_secondary)),
                        start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return sb;
        }

        /** The active preset; tap to change. Hidden if it has none, held while a task is out. */
        private void showPreset() {
            Platform p = platform;
            preset.setVisibility(p.presets.isEmpty() ? View.GONE : View.VISIBLE);
            String name = p.activePresetName;
            if (name.isEmpty())
                for (Platform.Preset x : p.presets) if (x.uid.equals(p.activePresetUid)) name = x.name;
            SpannableStringBuilder sb = new SpannableStringBuilder("Preset  ");
            sb.setSpan(new ForegroundColorSpan(ctx.getColor(R.color.text_secondary)), 0,
                    sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(name.isEmpty() ? "none" : name);
            preset.setText(sb);
            // one task in hand per platform: a preset change would replace one still being resent
            boolean requested = p.taskState == Platform.TaskState.REQUESTED;
            preset.setEnabled(!requested);
            preset.setAlpha(requested ? 0.4f : 1f);
        }
    }
}
