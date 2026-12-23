package com.atakmap.android.cottasking.plugin.Services;

import static com.atakmap.android.cottasking.plugin.Services.TaskSchema.TASKING_DETAIL;

import com.atakmap.android.cot.detail.CotDetailHandler;
import com.atakmap.android.cot.detail.CotDetailManager;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Platforms from their SA: one carrying {@code <Tasking>} is put in the {@link TaskingDataRegistry}.
 * Battery is not read here: ATAK's own handler puts {@code <status battery>} on the marker.
 */
public final class TaskingCotProcessor {

    private final MapView mv;
    private final TaskingDataRegistry data;
    private CotDetailHandler taskingDetailHandler;
    /** On each platform's marker: ATAK set or cleared its "stale". Not the UI thread. */
    private MapItem.OnMetadataChangedListener staleListener;
    /** The markers it is on, by platform uid. ATAK makes a new one if a deleted platform comes back. */
    private final Map<String, MapItem> markers = new ConcurrentHashMap<>();

    public TaskingCotProcessor(MapView mv, TaskingDataRegistry data) {
        this.mv = mv;
        this.data = data;
    }

    /**
     * @param onChanged run, on any thread, after each PLI (ATAK raises no map event for an unchanged
     *                  one) and when a platform goes stale or comes back
     */
    public void register(Runnable onChanged) {
        staleListener = (item, field) -> onChanged.run();
        CotDetailManager.getInstance().registerHandler(taskingDetailHandler = new CotDetailHandler(TASKING_DETAIL) {

            /** On the thread the SA arrived on. */
            @Override
            public CommsMapComponent.ImportResult toItemMetadata(MapItem item, CotEvent event, CotDetail tasking) {
                String uid = event.getUID();
                if (uid == null || uid.equals(MapView.getDeviceUid())) return CommsMapComponent.ImportResult.IGNORE;
                if (markers.put(uid, item) != item) item.addOnMetadataChangedListener("stale", staleListener);
                Platform p = TaskSchema.platform(uid, callsign(event), tasking);
                mv.post(() -> {
                    data.put(p);
                    onChanged.run();
                });
                return CommsMapComponent.ImportResult.SUCCESS;
            }

            /** Read only: a platform speaks for itself, so nothing is written back out. */
            @Override
            public boolean toCotDetail(MapItem item, CotEvent event, CotDetail root) {
                return false;
            }
        });
    }

    public void unregister() {
        if (taskingDetailHandler != null) CotDetailManager.getInstance().unregisterHandler(taskingDetailHandler);
        taskingDetailHandler = null;
        for (MapItem marker : markers.values()) marker.removeOnMetadataChangedListener("stale", staleListener);
        markers.clear();
    }

    private static String callsign(CotEvent event) {
        CotDetail contact = event.findDetail("contact");
        String cs = contact == null ? null : contact.getAttribute("callsign");
        return cs == null || cs.isEmpty() ? event.getUID() : cs;
    }
}
