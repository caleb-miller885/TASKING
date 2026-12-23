package com.atakmap.android.cottasking.plugin.Panes;

import android.view.View;
import android.widget.TextView;

import com.atakmap.android.cottasking.plugin.R;

/** The two tabs at the bottom of each pane (pane_tabs.xml). Tapping one opens that pane. */
final class PaneTabs {

    private final TextView platforms, spotreps;

    /** @param onSpotreps true in the {@link SpotrepsPane}, false in the {@link LandingPane} */
    PaneTabs(View root, TaskingPaneRegistry registry, boolean onSpotreps) {
        platforms = root.findViewById(R.id.tab_btn_platforms);
        platforms.setOnClickListener(v -> registry.showLandingPane());
        platforms.setSelected(!onSpotreps);
        spotreps = root.findViewById(R.id.tab_btn_spotreps);
        spotreps.setOnClickListener(v -> registry.showSpotrepsPane());
        spotreps.setSelected(onSpotreps);
    }

    void showCounts(int platformCount, int spotrepCount) {
        platforms.setText("Platforms  " + platformCount);
        spotreps.setText("Spotreps  " + spotrepCount);
    }
}
