package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cot.detail.CotDetailHandler;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.comms.CommsMapComponent.ImportResult;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;

/**
 * Platforms from their SA: one carrying {@code <Tasking>} is put in the {@link TaskingDataRegistry}.
 * Battery is not read here: ATAK's own handler puts {@code <status battery>} on the marker.
 */
final class TaskingDetailHandler extends CotDetailHandler {

    private final MapView mv;
    private final TaskingDataRegistry data;

    TaskingDetailHandler(MapView mv, TaskingDataRegistry data) {
        super(TaskSchema.TASKING_DETAIL);
        this.mv = mv;
        this.data = data;
    }

    /** On the thread the SA arrived on. */
    @Override
    public ImportResult toItemMetadata(MapItem item, CotEvent event, CotDetail d) {
        String uid = event.getUID();
        if (uid == null || uid.equals(MapView.getDeviceUid())) return ImportResult.IGNORE;
        Platform p = TaskSchema.platform(uid, callsign(event), d);
        mv.post(() -> data.put(p));
        return ImportResult.SUCCESS;
    }

    @Override
    public boolean toCotDetail(MapItem item, CotEvent event, CotDetail root) {
        return false;   // a platform speaks for itself
    }

    private static String callsign(CotEvent event) {
        CotDetail contact = event.findDetail("contact");
        String cs = contact == null ? null : contact.getAttribute("callsign");
        return cs == null || cs.isEmpty() ? event.getUID() : cs;
    }
}
