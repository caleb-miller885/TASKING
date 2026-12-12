package com.atakmap.android.cottasking.plugin;

import android.content.Context;

import com.atak.plugins.impl.PluginContextProvider;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Panes.TaskingPaneRegistry;
import com.atakmap.android.cottasking.plugin.Panes.TaskingPreferenceFragment;
import com.atakmap.app.preferences.ToolsPreferenceFragment;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.maps.MapView;

import gov.tak.api.plugin.IPlugin;
import gov.tak.api.plugin.IServiceController;
import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.ToolbarItem;
import gov.tak.api.ui.ToolbarItemAdapter;
import gov.tak.platform.marshal.MarshalManager;

/**
 * Start/stop tasking of platforms over CoT, on mesh radios or through a TAK Server.
 * <ul>
 *   <li>{@link TaskingDataRegistry}: the shared state, one entry per platform;</li>
 *   <li>{@link TaskingServiceRegistry}: everything that writes it (platforms' SA, the tracker);</li>
 *   <li>{@link TaskingPaneRegistry}: the UI, which draws from it (toolbar button).</li>
 * </ul>
 * The services tick once a second, which redraws the pane if it is open.
 */
public class CotTaskingPlugin implements IPlugin {

    private final Context pluginContext;
    private final IHostUIService uiService;
    private final MapView mv;
    private final ToolbarItem toolbarItem;

    private final TaskingDataRegistry data;
    private TaskingServiceRegistry services;
    private TaskingPaneRegistry paneRegistry;

    public CotTaskingPlugin(IServiceController serviceController) {
        pluginContext = serviceController.getService(PluginContextProvider.class).getPluginContext();
        pluginContext.setTheme(R.style.ATAKPluginTheme);
        uiService = serviceController.getService(IHostUIService.class);
        mv = MapView.getMapView();
        data = new TaskingDataRegistry();

        toolbarItem = new ToolbarItem.Builder(
                pluginContext.getString(R.string.app_name),
                MarshalManager.marshal(
                        pluginContext.getDrawable(R.drawable.ic_launcher),
                        android.graphics.drawable.Drawable.class,
                        gov.tak.api.commons.graphics.Bitmap.class))
                .setListener(new ToolbarItemAdapter() {
                    @Override
                    public void onClick(ToolbarItem item) {
                        if (paneRegistry != null) paneRegistry.showTaskingPane();
                    }
                })
                .setIdentifier(pluginContext.getPackageName())
                .build();
    }

    @Override
    public void onStart() {
        if (uiService == null) return;
        services = new TaskingServiceRegistry(mv, data);
        paneRegistry = new TaskingPaneRegistry(uiService, pluginContext, mv, services, data);
        services.onStart(paneRegistry::refresh);
        uiService.addToolbarItem(toolbarItem);
        ToolsPreferenceFragment.register(new ToolsPreferenceFragment.ToolPreference(
                pluginContext.getString(R.string.app_name), "CoT Tasking settings",
                TaskingPreferenceFragment.KEY, pluginContext.getDrawable(R.drawable.ic_launcher),
                new TaskingPreferenceFragment(pluginContext)));
    }

    @Override
    public void onStop() {
        if (uiService == null) return;
        uiService.removeToolbarItem(toolbarItem);
        ToolsPreferenceFragment.unregister(TaskingPreferenceFragment.KEY);
        if (paneRegistry != null) {
            paneRegistry.onStop();
            paneRegistry = null;
        }
        if (services != null) {
            services.onStop();
            services = null;
        }
    }
}
