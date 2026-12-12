package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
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
        if (!uiService.isPaneVisible(taskingPane.pane)) uiService.showPane(taskingPane.pane, null);
    }

    /** Redraws the pane if it is open. UI thread. */
    public void refresh() {
        if (isOpen()) taskingPane.refresh();
    }

    public void onStop() {
        if (isOpen()) uiService.closePane(taskingPane.pane);
    }

    private boolean isOpen() {
        return taskingPane != null && uiService.isPaneVisible(taskingPane.pane);
    }
}
