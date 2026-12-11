package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.cottasking.plugin.Services.Task;
import com.atakmap.android.cottasking.plugin.Services.TaskTransport;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;

/**
 * Two tabs. Platforms: tick platforms, pick a route, Start or Stop; each platform row has three
 * traffic lights (connection, pipeline, tasking). Spotreps: {@link SpotrepsTab}.
 *
 * {@link #getPane()} builds the pane the first time ({@link #initPane} binds its views);
 * {@link #refresh()} redraws it from the {@link TaskingDataRegistry} only.
 */
public final class TaskingPane {

    private final Context ctx;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;
    /** Ticked platform UIDs; kept across refreshes. */
    private final Set<String> selected = new HashSet<>();

    private Pane pane;
    private LinearLayout platformsList;
    private TextView tvNoPlatforms;
    private RadioGroup route;
    private List<String> shownPlatforms = new ArrayList<>();
    private View tabPlatforms, tabSpotreps;
    private SpotrepsTab spotrepsTab;

    public TaskingPane(Context pluginContext, MapView mv, TaskingServiceRegistry services,
            TaskingDataRegistry data) {
        this.ctx = pluginContext;
        this.mv = mv;
        this.services = services;
        this.data = data;
    }

    public Pane getPane() {
        if (pane == null) {
            View root = PluginLayoutInflater.inflate(ctx, R.layout.tasking_pane, null);
            initPane(root);
            pane = new PaneBuilder(root)
                    .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                    .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4D)
                    .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.6D)
                    .build();
        }
        return pane;
    }

    private void initPane(View root) {
        platformsList = root.findViewById(R.id.platforms);
        tvNoPlatforms = root.findViewById(R.id.tv_no_platforms);
        route = root.findViewById(R.id.commsRoute);
        root.findViewById(R.id.btn_select_all).setOnClickListener(v -> {
            if (selected.containsAll(shownPlatforms)) selected.clear();
            else selected.addAll(shownPlatforms);
            refresh();
        });
        root.findViewById(R.id.btn_start).setOnClickListener(v -> send(Task.Command.START));
        root.findViewById(R.id.btn_stop).setOnClickListener(v -> send(Task.Command.STOP));

        tabPlatforms = root.findViewById(R.id.tab_platforms);
        tabSpotreps = root.findViewById(R.id.tab_spotreps);
        spotrepsTab = new SpotrepsTab(ctx, data, root.findViewById(R.id.spotreps),
                root.findViewById(R.id.tv_no_spotreps));
        root.findViewById(R.id.tab_btn_platforms).setOnClickListener(v -> showTab(false));
        root.findViewById(R.id.tab_btn_spotreps).setOnClickListener(v -> showTab(true));
    }

    private void showTab(boolean spotreps) {
        tabPlatforms.setVisibility(spotreps ? View.GONE : View.VISIBLE);
        tabSpotreps.setVisibility(spotreps ? View.VISIBLE : View.GONE);
        refresh();
    }

    /** Redraws the visible tab from the registry. Main thread. */
    public void refresh() {
        if (platformsList == null) return;   // not built yet
        if (tabSpotreps.getVisibility() == View.VISIBLE) spotrepsTab.refresh();
        else refreshPlatforms();
    }

    private void refreshPlatforms() {
        List<Platform> platforms = data.all();
        shownPlatforms = new ArrayList<>();
        platformsList.removeAllViews();
        for (Platform p : platforms) {
            final String uid = p.uid;
            shownPlatforms.add(uid);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox cb = new CheckBox(ctx);
            cb.setText(p.callsign);
            cb.setChecked(selected.contains(uid));
            cb.setOnCheckedChangeListener((b, on) -> {
                if (on) selected.add(uid);
                else selected.remove(uid);
            });
            row.addView(cb, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(light(p.connection.name(), colour(p.connection)));
            row.addView(light(p.pipeline.name(), colour(p.pipeline)));
            row.addView(p.requested ? light("REQUESTED", BLUE)
                    : light(p.tasking.name(), colour(p.tasking)));
            platformsList.addView(row);

            if (!p.taskReason.isEmpty()) {
                TextView why = new TextView(ctx);
                why.setText("      " + p.taskReason);
                why.setTextColor(RED);
                platformsList.addView(why);
            }
        }
        selected.retainAll(shownPlatforms);
        tvNoPlatforms.setVisibility(platforms.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void send(Task.Command command) {
        List<String> targets = new ArrayList<>();
        for (String uid : shownPlatforms)
            if (selected.contains(uid)) targets.add(uid);
        if (targets.isEmpty()) {
            Toast.makeText(mv.getContext(), "Tick at least one platform", Toast.LENGTH_SHORT).show();
            return;
        }
        services.task(command, targets, selectedRoute());
    }

    private TaskTransport.CommsRoute selectedRoute() {
        int id = route.getCheckedRadioButtonId();
        if (id == R.id.route_mesh) return TaskTransport.CommsRoute.MESH;
        if (id == R.id.route_server) return TaskTransport.CommsRoute.SERVER;
        return TaskTransport.CommsRoute.AUTO;
    }

    private static final int GREEN = Color.rgb(90, 200, 90);
    private static final int YELLOW = Color.rgb(235, 200, 60);
    private static final int RED = Color.rgb(230, 80, 70);
    private static final int BLUE = Color.rgb(110, 170, 240);

    private static int colour(Platform.Connection c) {
        switch (c) {
            case CONNECTED: return GREEN;
            case STALE: return YELLOW;
            default: return RED;
        }
    }

    private static int colour(Platform.Pipeline p) {
        switch (p) {
            case RUNNING: return GREEN;
            case PAUSED: return YELLOW;
            default: return RED;
        }
    }

    private static int colour(Platform.Tasking t) {
        switch (t) {
            case READY: return GREEN;
            case EXECUTING: return YELLOW;
            default: return RED;
        }
    }

    /** One traffic light: the status name on its colour. */
    private TextView light(String text, int colour) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(11);
        tv.setTextColor(Color.BLACK);
        tv.setBackgroundColor(colour);
        tv.setPadding(10, 4, 10, 4);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(6, 0, 0, 0);
        tv.setLayoutParams(lp);
        return tv;
    }
}
