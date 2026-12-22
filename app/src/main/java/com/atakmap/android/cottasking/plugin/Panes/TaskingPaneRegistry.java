package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;

import gov.tak.api.ui.IHostUIService;

/** The plugin's UI. The pane is built the first time it is opened. */
public class TaskingPaneRegistry {

    private final IHostUIService uiService;
    private final Context pluginContext;
    private final MapView mv;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;

    private TaskingPane taskingPane;
    private final Runnable redraw = () -> {
        if (isOpen()) taskingPane.refresh();
    };
    /** It isn't redrawn while hidden, so catch up when it is back. */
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

    /** Toolbar button. */
    public void showTaskingPane() {
        if (taskingPane == null)
            taskingPane = new TaskingPane(pluginContext, mv, services, data);
        taskingPane.refresh();
        if (!uiService.isPaneVisible(taskingPane.pane)) uiService.showPane(taskingPane.pane, lifecycle);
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

    public void onStop() {
        mv.removeCallbacks(redraw);
        if (isOpen()) uiService.closePane(taskingPane.pane);
    }

    private boolean isOpen() {
        return taskingPane != null && uiService.isPaneVisible(taskingPane.pane);
    }
}
