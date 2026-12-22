package com.atakmap.android.cottasking.plugin.Services;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.atakmap.android.attachment.AttachmentBroadcastReceiver;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the plugin runs besides its UI:
 * <ul>
 *   <li>{@link TaskingCotProcessor}: platforms, from their SA, into the data registry, and when they go stale;</li>
 *   <li>{@link TaskTracker}: sends start/stop and follows the replies;</li>
 *   <li>a receiver for a spotrep's imagery arriving, which ATAK broadcasts and raises no map event for;</li>
 *   <li>what ATAK already knows, read from its markers: {@link #marker},
 *       {@link #connection}, {@link #battery} and {@link #spotreps}.</li>
 * </ul>
 */
public class TaskingServiceRegistry {

    public final TaskTracker tracker;
    private final TaskingCotProcessor platforms;
    private final MapView mv;
    private final TaskingDataRegistry data;
    private BroadcastReceiver imageryReceiver;

    public TaskingServiceRegistry(MapView mv, TaskingDataRegistry data) {
        this.mv = mv;
        this.data = data;
        platforms = new TaskingCotProcessor(mv, data);
        tracker = new TaskTracker(mv, data);
    }

    /** @param onChanged run, on any thread, when something the pane shows changed without a map event */
    public void onStart(Runnable onChanged) {
        platforms.register(onChanged);
        tracker.register(onChanged);

        AtakBroadcast.DocumentedIntentFilter filter = new AtakBroadcast.DocumentedIntentFilter();
        filter.addAction(AttachmentBroadcastReceiver.ATTACHMENT_RECEIVED);
        AtakBroadcast.getInstance().registerReceiver(imageryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                onChanged.run();
            }
        }, filter);
    }

    public void onStop() {
        if (imageryReceiver != null) AtakBroadcast.getInstance().unregisterReceiver(imageryReceiver);
        imageryReceiver = null;
        tracker.unregister();
        platforms.unregister();
        data.clear();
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
     * From the platform's marker. ATAK marks it stale when SA stops, clears that when SA comes
     * back, and in time deletes it (its own stale-item setting).
     */
    public Platform.Connection connection(Platform p) {
        MapItem marker = marker(p);
        if (marker == null) return Platform.Connection.DISCONNECTED;
        return marker.getMetaBoolean("stale", false)
                ? Platform.Connection.STALE : Platform.Connection.CONNECTED;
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
