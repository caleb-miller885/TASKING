package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapView;

import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.Pane;

/**
 * The plugin's UI. Each pane is made the first time it is asked for ({@link #getTaskingPane()}).
 * Redraws when the services say a platform changed.
 */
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
        services.setPlatformListener(this::onPlatformChanged);
    }

    // ── Pane accessors ────────────────────────────────────────────────────────

    private TaskingPane getTaskingPane() {
        if (taskingPane == null)
            taskingPane = new TaskingPane(pluginContext, mv, services, data);
        return taskingPane;
    }

    // ── Show panes ────────────────────────────────────────────────────────────

    /** Toolbar button. */
    public void showTaskingPane() {
        Pane pane = getTaskingPane().getPane();
        getTaskingPane().refresh();
        if (!uiService.isPaneVisible(pane)) uiService.showPane(pane, null);
    }

    // ── Updates ───────────────────────────────────────────────────────────────

    /** From the services, any thread: a platform changed, redraw if the pane is open. */
    private void onPlatformChanged(String uid) {
        runOnMainThread(() -> {
            if (taskingPane != null && uiService.isPaneVisible(taskingPane.getPane()))
                taskingPane.refresh();
        });
    }

    private void runOnMainThread(Runnable r) {
        mv.post(r);
    }

    public void onStop() {
        services.setPlatformListener(null);
        if (taskingPane != null && uiService.isPaneVisible(taskingPane.getPane()))
            uiService.closePane(taskingPane.getPane());
    }
}
