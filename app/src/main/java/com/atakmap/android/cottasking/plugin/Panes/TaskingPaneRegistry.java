package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;

import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.Pane;

/** The plugin's UI. The pane is built the first time it is opened. */
public class TaskingPaneRegistry {

    private final IHostUIService uiService;
    private final Context pluginContext;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;

    private TaskingPane taskingPane;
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

    private TaskingPane getTaskingPane() {
        if (taskingPane == null)
            taskingPane = new TaskingPane(pluginContext, mv, services, data);
        return taskingPane;
    }

    /**
     * Toolbar button. The pane is retained, and showPane won't bring one to the front from under
     * another, so it is closed and shown again. closePane is queued: the show must queue behind it.
     */
    public void showTaskingPane() {
        Pane pane = getTaskingPane().pane;
        if (uiService.isPaneVisible(pane)) return;
        uiService.closePane(pane);
        uiService.queueEvent(() -> uiService.showPane(pane, lifecycle));
    }

    /** A map item was added, changed or removed: redraws if it is a platform or one's spotrep. UI thread. */
    public void onItemChanged(MapItem item) {
        if (data.get(item.getUID()) != null
                || data.get(item.getMetaString("parent_uid", null)) != null) refresh();
    }

    /** Redraws the pane if it is open: soon, and once however many ask together. Any thread. */
    public void refresh() {
        mv.removeCallbacks(redraw);
        mv.post(redraw);
    }

    private void redraw() {
        if (taskingPane != null && uiService.isPaneVisible(taskingPane.pane)) taskingPane.refresh();
    }

    public void onStop() {
        mv.removeCallbacks(redraw);
        if (taskingPane != null) uiService.closePane(taskingPane.pane);   // even if under another
    }
}
