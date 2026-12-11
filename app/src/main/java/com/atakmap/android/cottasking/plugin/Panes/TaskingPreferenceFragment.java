package com.atakmap.android.cottasking.plugin.Panes;

import android.annotation.SuppressLint;
import android.content.Context;

import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.preference.PluginPreferenceFragment;

/** The plugin's settings, under ATAK's Settings → Tool Preferences. */
public class TaskingPreferenceFragment extends PluginPreferenceFragment {

    public static final String KEY = "cottasking_preferences";
    public static final String DISCONNECT_AFTER_S = "cottasking_disconnect_after_s";
    public static final int DEFAULT_DISCONNECT_AFTER_S = 30;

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
}
