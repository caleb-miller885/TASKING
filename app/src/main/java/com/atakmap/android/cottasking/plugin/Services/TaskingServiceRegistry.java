package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.maps.MapView;

import java.util.List;

/**
 * Everything the plugin runs besides its UI. All of it writes the shared
 * {@link TaskingDataRegistry}:
 * <ul>
 *   <li>{@link TaskableDetailHandler}: a platform's SA adds or updates it (pipeline, tasking),
 *       and ATAK's stale / removed marker gives its connection;</li>
 *   <li>{@link TaskTracker}: send start/stop, per-platform ack and retries; REQUESTED until the
 *       platform replies;</li>
 *   <li>{@link SpotrepListener}: spot reports (marker + data package) from platforms;</li>
 *   <li>{@link TaskTransport}: CoT in and out (mesh or TAK Server, Commo routes).</li>
 * </ul>
 */
public class TaskingServiceRegistry implements TaskTransport.Receiver {

    /** Told when a platform in the data registry changed. Called on any thread. */
    public interface PlatformListener {
        void onPlatformChanged(String uid);
    }

    private volatile PlatformListener platformListener;

    public final TaskTransport transport = new TaskTransport();
    public final TaskableDetailHandler discovery;
    public final SpotrepListener spotreps;
    public final TaskTracker tracker;
    public final String selfUid;
    private final String selfCallsign;
    private final TaskingDataRegistry data;

    public TaskingServiceRegistry(MapView mv, TaskingDataRegistry data) {
        this.data = data;
        selfUid = MapView.getDeviceUid();
        selfCallsign = mv.getDeviceCallsign();
        discovery = new TaskableDetailHandler(mv, data, this, selfUid);
        spotreps = new SpotrepListener(mv, data, this);
        tracker = new TaskTracker(transport, selfUid, data, this);
    }

    public void onStart() {
        discovery.register();
        spotreps.register();
        tracker.start();
        transport.start(this);
    }

    public void onStop() {
        transport.stop();
        tracker.stop();
        spotreps.unregister();
        discovery.unregister();
        data.clear();
    }

    public void setPlatformListener(PlatformListener l) {
        platformListener = l;
    }

    /** After changing a platform in the data registry. */
    void platformChanged(String uid) {
        PlatformListener l = platformListener;
        if (l != null) l.onPlatformChanged(uid);
    }

    /** Sends {@code command} to {@code platformUids} by {@code commsRoute}. */
    public void task(Task.Command command, List<String> platformUids,
            TaskTransport.CommsRoute commsRoute) {
        tracker.send(Task.create(command, platformUids, selfUid, selfCallsign), commsRoute);
    }

    @Override
    public void onReply(TaskReply reply) {
        tracker.onReply(reply);
    }
}
