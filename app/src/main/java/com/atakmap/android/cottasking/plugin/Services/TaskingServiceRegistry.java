package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cot.detail.CotDetailManager;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Panes.TaskingPreferenceFragment;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.preference.AtakPreferences;
import com.atakmap.coremap.maps.time.CoordinatedTime;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the plugin runs besides its UI:
 * <ul>
 *   <li>{@link TaskingDetailHandler}: platforms, from their SA, into the data registry;</li>
 *   <li>{@link TaskTracker}: sends start/stop and follows the replies;</li>
 *   <li>a one second tick, for the tracker's resends and to redraw the open pane;</li>
 *   <li>what ATAK already knows, read from its markers: {@link #marker},
 *       {@link #connection}, {@link #battery} and {@link #spotreps}.</li>
 * </ul>
 */
public class TaskingServiceRegistry {

    private static final long TICK_MS = 1000;

    public final TaskTracker tracker;
    private final TaskingDetailHandler platforms;
    private final MapView mv;
    private final TaskingDataRegistry data;
    private final Runnable tick = this::tick;
    private Runnable onTick = () -> { };

    public TaskingServiceRegistry(MapView mv, TaskingDataRegistry data) {
        this.mv = mv;
        this.data = data;
        platforms = new TaskingDetailHandler(mv, data);
        tracker = new TaskTracker(mv, data);
    }

    /** @param onTick run every second on the UI thread */
    public void onStart(Runnable onTick) {
        this.onTick = onTick;
        CotDetailManager.getInstance().registerHandler(platforms);
        tracker.start();
        mv.postDelayed(tick, TICK_MS);
    }

    public void onStop() {
        mv.removeCallbacks(tick);
        tracker.stop();
        CotDetailManager.getInstance().unregisterHandler(platforms);
        data.clear();
    }

    private void tick() {
        tracker.tick();
        onTick.run();
        mv.postDelayed(tick, TICK_MS);
    }

    /** The platform on the map, or null if ATAK has deleted it. */
    public MapItem marker(Platform p) {
        return mv.getMapItem(p.uid);
    }

    /** Battery percent from the platform's {@code <status battery>}, as ATAK put it on the marker; -1 if unknown. */
    public int battery(Platform p) {
        MapItem marker = marker(p);
        long b = marker == null ? -1 : marker.getMetaLong("battery", -1);
        return b >= 0 && b <= 100 ? (int) b : -1;
    }

    /**
     * From the platform's marker. ATAK marks it stale when SA stops and notes when, clears that
     * when SA comes back, and in time deletes it.
     */
    public Platform.Connection connection(Platform p) {
        MapItem marker = marker(p);
        if (marker == null) return Platform.Connection.DISCONNECTED;
        if (!marker.getMetaBoolean("stale", false)) return Platform.Connection.CONNECTED;
        long now = new CoordinatedTime().getMilliseconds();   // the clock ATAK sets staleTime from
        return now - marker.getMetaLong("staleTime", now) < disconnectAfterMs()
                ? Platform.Connection.STALE : Platform.Connection.DISCONNECTED;
    }

    private long disconnectAfterMs() {
        String s = AtakPreferences.getInstance(mv.getContext()).get(
                TaskingPreferenceFragment.DISCONNECT_AFTER_S,
                String.valueOf(TaskingPreferenceFragment.DEFAULT_DISCONNECT_AFTER_S));
        try {
            return Long.parseLong(s.trim()) * 1000;
        } catch (NumberFormatException e) {
            return TaskingPreferenceFragment.DEFAULT_DISCONNECT_AFTER_S * 1000L;
        }
    }

    /**
     * The platforms' spot reports, newest first: the markers ATAK made from CoT that links to a
     * platform as its parent.
     */
    public List<MapItem> spotreps() {
        List<MapItem> spots = new ArrayList<>();
        mv.getRootGroup().deepForEachItem(item -> {
            String parent = item.getMetaString("parent_uid", null);
            if (parent != null && data.get(parent) != null) spots.add(item);
            return false;   // keep going
        });
        spots.sort((a, b) -> Long.compare(b.getSerialId(), a.getSerialId()));
        return spots;
    }
}
