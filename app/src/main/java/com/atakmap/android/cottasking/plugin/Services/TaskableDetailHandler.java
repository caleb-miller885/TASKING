package com.atakmap.android.cottasking.plugin.Services;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.atakmap.android.contact.ContactStatusReceiver;
import com.atakmap.android.cot.detail.CotDetailHandler;
import com.atakmap.android.cot.detail.CotDetailManager;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.Panes.TaskingPreferenceFragment;
import com.atakmap.android.preference.AtakPreferences;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.ipc.AtakBroadcast.DocumentedIntentFilter;
import com.atakmap.android.maps.MapEvent;
import com.atakmap.android.maps.MapEventDispatcher;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;

/**
 * Platforms from their SA, in the CotDetailHandler pattern. An SA carrying
 * {@code <__taskable pipeline="..." tasking="..." reason="..."/>} is put in the
 * {@link TaskingDataRegistry}: pipeline and tasking as the platform reports them, and
 * CONNECTED, because it just arrived (over mesh or a server, it doesn't matter which).
 *
 * Platforms are team members (their SA has {@code <__group>}), so ATAK reports the rest, the
 * same way it does for its own contact list:
 * <ul>
 *   <li>CotMarkerRefresher broadcasts ITEM_STALE when no SA has come for 1.5 × the SA's stale
 *       window, and ITEM_REFRESHED when one comes again: STALE / CONNECTED;</li>
 *   <li>still STALE after the plugin's "Disconnected after" setting (Tool Preferences), or
 *       ATAK deleted the marker (ITEM_REMOVED): DISCONNECTED. The platform stays listed; its
 *       next SA brings it back.</li>
 * </ul>
 */
public class TaskableDetailHandler extends BroadcastReceiver
        implements MapEventDispatcher.MapEventDispatchListener {

    private final MapView mv;
    private final TaskingDataRegistry data;
    private final TaskingServiceRegistry services;
    private final String selfUid;
    private CotDetailHandler handler;

    public TaskableDetailHandler(MapView mv, TaskingDataRegistry data,
            TaskingServiceRegistry services, String selfUid) {
        this.mv = mv;
        this.data = data;
        this.services = services;
        this.selfUid = selfUid;
    }

    public void register() {
        CotDetailManager.getInstance().registerHandler(
                handler = new CotDetailHandler(TaskSchema.TASKABLE_DETAIL) {
                    @Override
                    public CommsMapComponent.ImportResult toItemMetadata(MapItem item,
                            CotEvent event, CotDetail d) {
                        String uid = event.getUID();
                        if (uid == null || uid.equals(selfUid))
                            return CommsMapComponent.ImportResult.IGNORE;
                        String reason = d.getAttribute("reason");
                        data.put(new Platform(uid, callsign(event),
                                TaskSchema.pipeline(d.getAttribute("pipeline")),
                                TaskSchema.tasking(d.getAttribute("tasking")),
                                reason == null ? "" : reason));
                        services.platformChanged(uid);
                        return CommsMapComponent.ImportResult.SUCCESS;
                    }

                    @Override
                    public boolean toCotDetail(MapItem item, CotEvent event, CotDetail root) {
                        return false;   // a platform speaks for itself
                    }
                });

        DocumentedIntentFilter filter = new DocumentedIntentFilter();
        filter.addAction(ContactStatusReceiver.ITEM_STALE);
        filter.addAction(ContactStatusReceiver.ITEM_REFRESHED);
        AtakBroadcast.getInstance().registerReceiver(this, filter);
        mv.getMapEventDispatcher().addMapEventListener(MapEvent.ITEM_REMOVED, this);
    }

    public void unregister() {
        mv.getMapEventDispatcher().removeMapEventListener(MapEvent.ITEM_REMOVED, this);
        AtakBroadcast.getInstance().unregisterReceiver(this);
        if (handler != null) CotDetailManager.getInstance().unregisterHandler(handler);
        handler = null;
    }

    /** ITEM_STALE / ITEM_REFRESHED from CotMarkerRefresher, with the marker's uid. */
    @Override
    public void onReceive(Context context, Intent intent) {
        Platform p = data.get(intent.getStringExtra("uid"));
        if (p == null) return;
        boolean stale = ContactStatusReceiver.ITEM_STALE.equals(intent.getAction());
        p.connection = stale ? Platform.Connection.STALE : Platform.Connection.CONNECTED;
        services.platformChanged(p.uid);
        if (stale) mv.postDelayed(() -> disconnectIfStillStale(p), disconnectAfterMs());
    }

    /** Still STALE (no SA since) after the "Disconnected after" time: DISCONNECTED. */
    private void disconnectIfStillStale(Platform p) {
        if (p.connection != Platform.Connection.STALE) return;
        p.connection = Platform.Connection.DISCONNECTED;
        services.platformChanged(p.uid);
    }

    private long disconnectAfterMs() {
        String s = AtakPreferences.getInstance(mv.getContext()).get(
                TaskingPreferenceFragment.DISCONNECT_AFTER_S,
                String.valueOf(TaskingPreferenceFragment.DEFAULT_DISCONNECT_AFTER_S));
        try {
            return Math.max(0, Long.parseLong(s.trim())) * 1000;
        } catch (NumberFormatException e) {
            return TaskingPreferenceFragment.DEFAULT_DISCONNECT_AFTER_S * 1000L;
        }
    }

    /** ITEM_REMOVED: ATAK deleted the marker (stale too long, or the user removed it). */
    @Override
    public void onMapEvent(MapEvent event) {
        MapItem item = event.getItem();
        Platform p = item == null ? null : data.get(item.getUID());
        if (p == null) return;
        p.connection = Platform.Connection.DISCONNECTED;   // stays listed
        services.platformChanged(p.uid);
    }

    private static String callsign(CotEvent event) {
        CotDetail contact = event.findDetail("contact");
        String cs = contact == null ? null : contact.getAttribute("callsign");
        return cs == null || cs.isEmpty() ? event.getUID() : cs;
    }
}
