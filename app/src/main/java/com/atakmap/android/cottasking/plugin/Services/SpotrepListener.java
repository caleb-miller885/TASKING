package com.atakmap.android.cottasking.plugin.Services;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.atakmap.android.attachment.AttachmentBroadcastReceiver;
import com.atakmap.android.cottasking.plugin.Data.Spotrep;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.ipc.AtakBroadcast.DocumentedIntentFilter;
import com.atakmap.android.maps.MapEvent;
import com.atakmap.android.maps.MapEventDispatcher;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.missionpackage.api.MissionPackageApi;
import com.atakmap.android.missionpackage.file.MissionPackageManifest;
import com.atakmap.android.missionpackage.file.NameValuePair;
import com.atakmap.android.util.AttachmentManager;

/**
 * Spot reports from platforms. ATAK does all the receiving and importing; this only notices
 * the results and records them in the {@link TaskingDataRegistry}.
 *
 * <ol>
 *   <li>The platform sends the spot report marker. Its {@code <link uid="{platform}"/>} makes
 *       ATAK set the marker's {@code parent_uid}. ITEM_ADDED / ITEM_REFRESH on a marker whose
 *       parent is a known platform adds it as a spot report.</li>
 *   <li>The platform then sends a data package with the marker and its imagery, built the way
 *       ATAK sends a marker with attachments ({@code onReceiveAction=ATTACHMENT_RECEIVED} and
 *       {@code uid} in the manifest). ATAK imports it, files the images under
 *       attachments/&lt;uid&gt;/ and broadcasts ATTACHMENT_RECEIVED; we then read them with
 *       {@link AttachmentManager#getAttachments}.</li>
 *   <li>ITEM_REMOVED drops it.</li>
 * </ol>
 */
public class SpotrepListener extends BroadcastReceiver
        implements MapEventDispatcher.MapEventDispatchListener {

    private final MapView mv;
    private final TaskingDataRegistry data;
    private final TaskingServiceRegistry services;

    public SpotrepListener(MapView mv, TaskingDataRegistry data, TaskingServiceRegistry services) {
        this.mv = mv;
        this.data = data;
        this.services = services;
    }

    public void register() {
        MapEventDispatcher d = mv.getMapEventDispatcher();
        d.addMapEventListener(MapEvent.ITEM_ADDED, this);
        d.addMapEventListener(MapEvent.ITEM_REFRESH, this);
        d.addMapEventListener(MapEvent.ITEM_REMOVED, this);
        DocumentedIntentFilter filter = new DocumentedIntentFilter();
        filter.addAction(AttachmentBroadcastReceiver.ATTACHMENT_RECEIVED);
        AtakBroadcast.getInstance().registerReceiver(this, filter);
    }

    public void unregister() {
        AtakBroadcast.getInstance().unregisterReceiver(this);
        MapEventDispatcher d = mv.getMapEventDispatcher();
        d.removeMapEventListener(MapEvent.ITEM_ADDED, this);
        d.removeMapEventListener(MapEvent.ITEM_REFRESH, this);
        d.removeMapEventListener(MapEvent.ITEM_REMOVED, this);
    }

    /** The spot report marker arrived, changed or was removed. */
    @Override
    public void onMapEvent(MapEvent event) {
        MapItem item = event.getItem();
        if (item == null) return;
        if (MapEvent.ITEM_REMOVED.equals(event.getType())) {
            Spotrep s = data.getSpotrep(item.getUID());
            if (s == null) return;
            data.removeSpotrep(s.uid);
            services.platformChanged(s.platformUid);
            return;
        }
        update(item);
    }

    /** ATTACHMENT_RECEIVED: ATAK has imported a data package and attached its files. */
    @Override
    public void onReceive(Context context, Intent intent) {
        MissionPackageManifest manifest = intent.getParcelableExtra(
                MissionPackageApi.INTENT_EXTRA_MISSIONPACKAGEMANIFEST);
        if (manifest == null) return;
        NameValuePair uid = manifest.getConfiguration().getParameter("uid");
        if (uid == null || !uid.isValid()) return;
        MapItem item = mv.getMapItem(uid.getValue());
        if (item != null) update(item);
    }

    /** Adds or updates the spot report for {@code item}, if a known platform sent it. */
    private void update(MapItem item) {
        String platformUid = item.getMetaString("parent_uid", null);
        if (platformUid == null || data.get(platformUid) == null) return;
        Spotrep s = data.getSpotrep(item.getUID());
        if (s == null) {
            s = new Spotrep(item.getUID(), platformUid, title(item),
                    item.getMetaString("remarks", ""), System.currentTimeMillis());
            data.putSpotrep(s);
        } else {
            s.title = title(item);
            s.remarks = item.getMetaString("remarks", "");
        }
        s.files = AttachmentManager.getAttachments(item.getUID());
        services.platformChanged(platformUid);
    }

    private static String title(MapItem item) {
        String t = item.getTitle();
        return t == null || t.isEmpty() ? item.getUID() : t;
    }
}
