package com.atakmap.android.cottasking.plugin.Panes;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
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
 * Two tabs. Platforms: tick platforms, then Start or Stop; each row says what matters about that
 * platform now. Spotreps: {@link SpotrepsTab}.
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
        btnStart.setOnClickListener(v -> send("start"));
        btnStop = root.findViewById(R.id.btn_stop);
        btnStop.setOnClickListener(v -> send("stop"));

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
        btnSelectAll.setText(n > 0 && n == rows.size() ? "Clear all" : "Select all");
        btnSelectAll.setVisibility(rows.isEmpty() ? View.INVISIBLE : View.VISIBLE);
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

    private void selectAll() {
        boolean tick = ticked() < rows.size();
        for (Row r : rows.values()) r.box.setChecked(tick);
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

    private void send(String command) {
        for (Row r : rows.values())
            if (r.box.isChecked()) services.tracker.send(command, r.platform, ROUTES[route]);
        refresh();
    }

    /** One platform. */
    private final class Row {
        final Platform platform;
        final CheckBox box;
        private final TextView title, detail, pipeline;
        private final View locate;

        Row(Platform platform) {
            this.platform = platform;
            View v = PluginLayoutInflater.inflate(ctx, R.layout.row_platform, null);
            box = v.findViewById(R.id.row_select);
            title = v.findViewById(R.id.row_title);
            detail = v.findViewById(R.id.row_detail);
            pipeline = v.findViewById(R.id.row_pipeline);
            locate = v.findViewById(R.id.row_locate);
            v.setOnClickListener(x -> {
                box.toggle();
                showActions();
            });
            locate.setOnClickListener(x -> {
                MapItem marker = services.marker(platform);
                if (marker != null) MapTouchController.goTo(marker, false);
            });
            platformsList.addView(v);
        }

        void show() {
            Platform p = platform;
            title.setText(p.callsign);

            Platform.Connection c = services.connection(p);
            boolean lost = c == Platform.Connection.DISCONNECTED;
            pipeline.setText(p.pipeline.name());
            pipeline.setBackgroundTintList(ColorStateList.valueOf(ctx.getColor(
                    p.pipeline == Platform.Pipeline.RUNNING ? R.color.state_good
                            : p.pipeline == Platform.Pipeline.PAUSED ? R.color.state_warn
                            : R.color.state_idle)));
            pipeline.setAlpha(lost ? 0.35f : 1f);   // only what it last told us

            boolean here = services.marker(p) != null;
            locate.setEnabled(here);
            locate.setAlpha(here ? 1f : 0.3f);

            // the link first, because nothing else is current without it; then the task
            String link = lost ? "Link lost" : c == Platform.Connection.STALE ? "Link stale" : "";
            String task = task();
            detail.setText(link.isEmpty() || task.isEmpty() ? link + task : link + "  ·  " + task);
            detail.setTextColor(ctx.getColor(
                    lost || !p.requested && (!p.problem.isEmpty()
                            || p.tasking == Platform.Tasking.FAILED) ? R.color.state_bad
                    : c == Platform.Connection.STALE ? R.color.state_warn
                    : p.requested ? R.color.accent : R.color.text_secondary));
        }

        /** How its tasking is going: ours if it is under way or failed, else what it reports. */
        private String task() {
            Platform p = platform;
            if (p.requested) return "Sent " + p.command + ", waiting for reply";
            if (!p.problem.isEmpty()) return p.problem;
            if (p.tasking == Platform.Tasking.EXECUTING) return "Executing task";
            if (p.tasking == Platform.Tasking.FAILED)
                return "Task failed" + (p.taskReason.isEmpty() ? "" : ": " + p.taskReason);
            return "Ready";
        }
    }
}
