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

/**
 * Platforms from their SA: one carrying {@code <Tasking>} is put in the {@link TaskingDataRegistry}.
 * Battery is not read here: ATAK's own handler puts {@code <status battery>} on the marker.
 */
public final class TaskingCotProcessor {

    private final MapView mv;
    private final TaskingDataRegistry data;
    private CotDetailHandler taskingDetailHandler;

    public TaskingCotProcessor(MapView mv, TaskingDataRegistry data) {
        this.mv = mv;
        this.data = data;
    }

    public void register() {
        CotDetailManager.getInstance().registerHandler(taskingDetailHandler = new CotDetailHandler(TASKING_DETAIL) {

            /** On the thread the SA arrived on. */
            @Override
            public CommsMapComponent.ImportResult toItemMetadata(MapItem item, CotEvent event, CotDetail tasking) {
                String uid = event.getUID();
                if (uid == null || uid.equals(MapView.getDeviceUid())) return CommsMapComponent.ImportResult.IGNORE;
                Platform p = TaskSchema.platform(uid, callsign(event), tasking);
                mv.post(() -> data.put(p));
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
    }

    private static String callsign(CotEvent event) {
        CotDetail contact = event.findDetail("contact");
        String cs = contact == null ? null : contact.getAttribute("callsign");
        return cs == null || cs.isEmpty() ? event.getUID() : cs;
    }
}
