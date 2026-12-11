package com.atakmap.android.cottasking.plugin.Services;

import android.os.Bundle;

import com.atakmap.android.contact.Contact;
import com.atakmap.android.contact.Contacts;
import com.atakmap.android.cot.CotMapComponent;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.comms.CotDispatcher;
import com.atakmap.comms.CotServiceRemote;
import com.atakmap.commoncommo.CoTSendMethod;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.log.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Network in and out, the same way ATAK's GeoChat does it:
 * <ul>
 * <li><b>Send</b> with {@link CotDispatcher#dispatchToContacts}: Commo sends to each contact by the
 * path it learned it on: unicast TCP/UDP to the contact's SA endpoint over the mesh radios, or the
 * TAK Server stream with {@code <marti><dest/>} added. Several platforms = one call, one copy per
 * platform. {@link CommsRoute} picks the {@link CoTSendMethod}.</li>
 * <li><b>Receive</b> with {@link CommsMapComponent#addOnCotEventListener}: ATAK's CotMapAdapter
 * does not map {@code t-} / {@code y-} events, so it hands them to these listeners, from mesh and
 * server inputs alike.</li>
 * </ul>
 */
public class TaskTransport {

    private static final String TAG = "CotTasking.Transport";

    public enum CommsRoute {
        /** Commo's choice: direct mesh if heard in the last 60 s, else the TAK Server. */
        AUTO(CoTSendMethod.ANY),
        /** Mesh radios only (point to point). */
        MESH(CoTSendMethod.POINT_TO_POINT),
        /** TAK Server only. */
        SERVER(CoTSendMethod.TAK_SERVER);

        final CoTSendMethod method;

        CommsRoute(CoTSendMethod method) {
            this.method = method;
        }
    }

    public interface Receiver {
        void onReply(TaskReply reply);
    }

    private final CotServiceRemote.CotEventListener listener = this::onCotEvent;
    private volatile Receiver receiver;

    public void start(Receiver r) {
        receiver = r;
        CommsMapComponent.getInstance().addOnCotEventListener(listener);
    }

    public void stop() {
        CommsMapComponent cmc = CommsMapComponent.getInstance();
        if (cmc != null) cmc.removeOnCotEventListener(listener);
        receiver = null;
    }

    /**
     * Sends {@code event} to each of {@code uids}.
     * @return the UIDs it could not be sent to because they are not contacts.
     */
    public List<String> send(CotEvent event, List<String> uids, CommsRoute commsRoute) {
        List<String> missing = new ArrayList<>();
        List<Contact> contacts = new ArrayList<>();
        for (String uid : uids) {
            Contact c = Contacts.getInstance().getContactByUuid(uid);
            if (c == null) missing.add(uid);
            else contacts.add(c);
        }
        CotDispatcher out = CotMapComponent.getExternalDispatcher();
        if (out == null) {
            Log.e(TAG, "external dispatcher unavailable; not sent: " + event.getUID());
            return new ArrayList<>(uids);
        }
        if (!contacts.isEmpty()) out.dispatchToContacts(event, contacts, commsRoute.method);
        return missing;
    }

    private void onCotEvent(CotEvent event, Bundle extra) {
        Receiver r = receiver;
        if (r == null || event == null || event.getType() == null) return;
        try {
            if (event.getType().startsWith("y-")) {
                TaskReply reply = TaskSchema.parseReply(event);
                if (reply != null) r.onReply(reply);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "bad task event " + event.getUID(), e);
        }
    }
}
