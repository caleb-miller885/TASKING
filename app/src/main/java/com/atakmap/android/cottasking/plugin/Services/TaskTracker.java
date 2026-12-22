package com.atakmap.android.cottasking.plugin.Services;

import android.os.Bundle;

import com.atakmap.android.contact.Contacts;
import com.atakmap.android.cot.CotMapComponent;
import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.maps.MapView;
import com.atakmap.comms.CommsMapComponent;
import com.atakmap.comms.CotServiceRemote;
import com.atakmap.commoncommo.CoTSendMethod;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sends tasks to platforms and follows their replies, the way ATAK's GeoChat does it: out to a
 * contact (Commo picks mesh or TAK Server), in through a CoT listener, because ATAK makes no map
 * items from {@code t-} / {@code y-} events.
 *
 * A task is sent, then resent every {@link #RETRY_MS} on its own timer until the platform replies,
 * at most {@link #MAX_ATTEMPTS} times; with no reply it is FAILED. Any reply ends the resends: a long task
 * then follows the platform's replies to the final one. A platform has at most one task in hand: a
 * new one replaces it, so an old Start is never resent after a newer Stop. Everything but the
 * reply listener runs on the UI thread.
 */
public final class TaskTracker {

    private static final long RETRY_MS = 10_000;
    private static final int MAX_ATTEMPTS = 3;

    /** A task its platform hasn't replied to yet. */
    private static final class Pending {
        final CotEvent event;
        final CoTSendMethod method;
        int attempts;
        /** Its timer: the next resend, or giving up. */
        Runnable retry;

        Pending(CotEvent event, CoTSendMethod method) {
            this.event = event;
            this.method = method;
        }
    }

    private final MapView mv;
    private final TaskingDataRegistry data;
    /** By platform uid. Each has its timer set. */
    private final Map<String, Pending> pending = new HashMap<>();
    private CotServiceRemote.CotEventListener replyListener;
    private Runnable onTaskChanged;

    TaskTracker(MapView mv, TaskingDataRegistry data) {
        this.mv = mv;
        this.data = data;
    }

    /** @param onTaskChanged a task got a reply, or failed */
    void register(Runnable onTaskChanged) {
        this.onTaskChanged = onTaskChanged;
        CommsMapComponent.getInstance().addOnCotEventListener(replyListener = new CotServiceRemote.CotEventListener() {

            /** Any CoT that ATAK didn't make a map item from. Not the UI thread. */
            @Override
            public void onCotEvent(CotEvent event, Bundle extra) {
                CotDetail reply = TaskSchema.reply(event);
                if (reply != null) mv.post(() -> onReply(reply));
            }
        });
    }

    void unregister() {
        if (replyListener != null) CommsMapComponent.getInstance().removeOnCotEventListener(replyListener);
        replyListener = null;
        for (Pending p : pending.values()) mv.removeCallbacks(p.retry);
        pending.clear();
    }

    /** @param start true to start its pipeline, false to stop it */
    public void sendPipeline(boolean start, Platform platform, CoTSendMethod method) {
        send(start ? TaskSchema.START_PIPELINE : TaskSchema.STOP_PIPELINE,
                start ? "Start" : "Stop", null, platform, method);
    }

    /** Asks the platform to make {@code preset} its active preset. */
    public void setPreset(Platform platform, Platform.Preset preset, CoTSendMethod method) {
        send(TaskSchema.SET_PRESET, "Preset " + preset.name, preset.uid, platform, method);
    }

    /** @param label what the pane calls it ("Start", "Preset Wide") */
    private void send(String type, String label, String presetUid, Platform platform,
            CoTSendMethod method) {
        String taskUid = UUID.randomUUID().toString();
        platform.command = label;
        platform.taskId = taskUid;
        platform.taskState = Platform.TaskState.REQUESTED;
        platform.failReason = "";
        Pending p = new Pending(TaskSchema.task(taskUid, type, presetUid, platform.callsign,
                mv.getDeviceCallsign()), method);
        p.retry = () -> {
            if (p.attempts < MAX_ATTEMPTS) transmit(platform, p);
            else fail(platform, "no reply, it may still have acted");
        };
        cancel(platform);   // the task this one replaces
        pending.put(platform.uid, p);
        transmit(platform, p);
    }

    /** Sends it once, and sets its timer for the next try. */
    private void transmit(Platform platform, Pending p) {
        // ATAK only logs a send to a uid it doesn't know
        if (Contacts.getInstance().getContactByUuid(platform.uid) == null) {
            fail(platform, "not a contact, not sent");
            return;
        }
        p.attempts++;
        Bundle to = new Bundle();
        to.putStringArray("toUIDs", new String[] { platform.uid });
        // A copy: ATAK's pre-send processors may add to it. The "unreachable" list this returns is
        // no use: ATAK never removes the contacts it did send to.
        CotMapComponent.getExternalDispatcher().dispatch(new CotEvent(p.event), to, p.method);
        mv.postDelayed(p.retry, RETRY_MS);
    }

    /** Ends the resends of the platform's task, if it has one in hand. */
    private void cancel(Platform platform) {
        Pending p = pending.remove(platform.uid);
        if (p != null) mv.removeCallbacks(p.retry);
    }

    /** Stops resending. A reply that still turns up is applied. */
    private void fail(Platform platform, String reason) {
        cancel(platform);
        platform.taskState = Platform.TaskState.FAILED;
        platform.failReason = reason;
        onTaskChanged.run();
    }

    private void onReply(CotDetail reply) {
        if (!mv.getDeviceCallsign().equals(reply.getAttribute("dest"))) return;   // someone else's
        String taskUid = reply.getAttribute("task_uid");
        Platform platform = null;
        for (Platform p : data.all()) if (taskUid.equals(p.taskId)) platform = p;
        if (platform == null) return;   // an older task's, or after the final reply
        Platform.TaskState state = TaskSchema.state(reply.getAttribute("new_status"));
        cancel(platform);   // it heard us
        platform.taskState = state;
        platform.failReason = "";   // it may have been FAILED for want of this reply
        // after the final reply, a late ACCEPTED / IN_PROGRESS no longer matches
        if (!state.underWay()) platform.taskId = null;
        onTaskChanged.run();
    }
}
