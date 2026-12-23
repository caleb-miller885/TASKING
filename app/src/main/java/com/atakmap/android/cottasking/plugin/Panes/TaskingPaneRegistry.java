package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;

import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.Pane;

/** The plugin's UI: two panes, one open at a time. Each is built the first time it is opened. */
public class TaskingPaneRegistry {

    private final IHostUIService uiService;
    private final Context pluginContext;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;

    private LandingPane landingPane;
    private SpotrepsPane spotrepsPane;
    private final Runnable redraw = this::redraw;
    /** It isn't redrawn while hidden, so catch up when it is shown. */
    private final IHostUIService.IPaneLifecycleListener lifecycle =
            new IHostUIService.IPaneLifecycleListener() {
                @Override
                public void onPaneVisible(boolean visible) {
                    if (visible) refresh();
                }

                @Override
                public void onPaneClose() {
                }
            };

    public TaskingPaneRegistry(IHostUIService uiService, Context pluginContext, MapView mv,
            TaskingServiceRegistry services, TaskingDataRegistry data) {
        this.uiService = uiService;
        this.pluginContext = pluginContext;
        this.mv = mv;
        this.services = services;
        this.data = data;
    }

    private LandingPane getLandingPane() {
        if (landingPane == null)
            landingPane = new LandingPane(pluginContext, mv, services, data, this);
        return landingPane;
    }

    private SpotrepsPane getSpotrepsPane() {
        if (spotrepsPane == null)
            spotrepsPane = new SpotrepsPane(pluginContext, services, data, this);
        return spotrepsPane;
    }

    /** Toolbar button, and the Platforms tab. */
    public void showLandingPane() {
        show(getLandingPane().getPane(), spotrepsPane == null ? null : spotrepsPane.getPane());
    }

    /** The Spotreps tab. */
    public void showSpotrepsPane() {
        show(getSpotrepsPane().getPane(), landingPane == null ? null : landingPane.getPane());
    }

    /**
     * Shows {@code pane} in place of our other one. Both are retained, and showPane won't bring one
     * to the front from under another, so it is closed and shown again. closePane is queued: the show
     * must queue behind it. The other is closed last, once covered, so nothing flashes up between.
     */
    private void show(Pane pane, Pane other) {
        if (uiService.isPaneVisible(pane)) return;
        uiService.closePane(pane);
        uiService.queueEvent(() -> {
            uiService.showPane(pane, lifecycle);
            if (other != null) uiService.closePane(other);
        });
    }

    /** A map item was added, changed or removed: redraws if it is a platform or one's spotrep. UI thread. */
    public void onItemChanged(MapItem item) {
        if (data.get(item.getUID()) != null
                || data.get(item.getMetaString("parent_uid", null)) != null) refresh();
    }

    /** Redraws the open pane, if any: soon, and once however many ask together. Any thread. */
    public void refresh() {
        mv.removeCallbacks(redraw);
        mv.post(redraw);
    }

    private void redraw() {
        if (landingPane != null && uiService.isPaneVisible(landingPane.getPane())) landingPane.refresh();
        if (spotrepsPane != null && uiService.isPaneVisible(spotrepsPane.getPane())) spotrepsPane.refresh();
    }

    public void onStop() {
        mv.removeCallbacks(redraw);
        // even if under another
        if (landingPane != null) uiService.closePane(landingPane.getPane());
        if (spotrepsPane != null) uiService.closePane(spotrepsPane.getPane());
    }
}
