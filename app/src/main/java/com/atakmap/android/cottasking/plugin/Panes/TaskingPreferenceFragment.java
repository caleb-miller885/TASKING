package com.atakmap.android.cottasking.plugin.Panes;

import android.annotation.SuppressLint;
import android.content.Context;

import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.preference.AtakPreferences;
import com.atakmap.android.preference.PluginPreferenceFragment;
import com.atakmap.commoncommo.CoTSendMethod;

/** The plugin's settings, under ATAK's Settings, Tool Preferences. */
public class TaskingPreferenceFragment extends PluginPreferenceFragment {

    public static final String KEY = "cottasking_preferences";
    private static final String ROUTE = "cottasking_route";   // as in preferences.xml

    private static Context pluginContext;

    public TaskingPreferenceFragment() {
        super(pluginContext, R.xml.preferences);
    }

    @SuppressLint("ValidFragment")
    public TaskingPreferenceFragment(Context context) {
        super(context, R.xml.preferences);
        pluginContext = context;
    }

    @Override
    public String getSubTitle() {
        return getSubTitle("Tool Preferences", "CoT Tasking");
    }

    /** Auto is Commo's choice: mesh if it heard the platform directly lately, else the server. */
    static CoTSendMethod route() {
        switch (AtakPreferences.getInstance(MapView.getMapView().getContext()).get(ROUTE, "auto")) {
            case "mesh": return CoTSendMethod.POINT_TO_POINT;
            case "server": return CoTSendMethod.TAK_SERVER;
            default: return CoTSendMethod.ANY;
        }
    }
}
