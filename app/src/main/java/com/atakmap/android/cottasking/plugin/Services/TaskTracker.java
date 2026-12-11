package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.coremap.log.Log;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Tasker side: sends a task to its platforms and follows each platform's answer separately.
 *
 * A platform that has not replied is resent the task (same id) every {@link #RETRY_MS}, up to
 * {@link #MAX_ATTEMPTS}; then it is TIMEOUT. Resends go only to the platforms still silent. The
 * platform de-duplicates on the id, so a resend never acts twice; it just repeats its last reply.
 *
 * Tasking state is the platform's: its replies carry it ({@code tasking=}), as its SA does. The
 * only local state is {@link Platform#requested} (sent, no reply yet), for the UI. Only replies
 * to the platform's latest task are applied, so a late reply to an older task is ignored.
 */
public class TaskTracker {

    private static final String TAG = "CotTasking.Tracker";
    public static final long RETRY_MS = 5_000;
    public static final int MAX_ATTEMPTS = 4;
    private static final int KEEP = 50;

    /** One platform's progress on a task. */
    static final class Target {
        final String uid;
        volatile TaskState state = TaskState.SENT;
        volatile String reason = "";
        volatile int attempts;
        volatile long lastSentMs;

        Target(String uid) {
            this.uid = uid;
        }
    }

    /** A sent task. */
    static final class Entry {
        final Task task;
        final TaskTransport.CommsRoute commsRoute;
        final Map<String, Target> targets = new LinkedHashMap<>();

        Entry(Task task, TaskTransport.CommsRoute commsRoute) {
            this.task = task;
            this.commsRoute = commsRoute;
            for (String uid : task.targets) targets.put(uid, new Target(uid));
        }

        List<Target> targets() {
            synchronized (targets) {
                return new ArrayList<>(targets.values());
            }
        }
    }

    private final TaskTransport transport;
    private final String selfUid;
    private final TaskingDataRegistry data;
    private final TaskingServiceRegistry services;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private ScheduledExecutorService timer;

    public TaskTracker(TaskTransport transport, String selfUid, TaskingDataRegistry data,
            TaskingServiceRegistry services) {
        this.transport = transport;
        this.selfUid = selfUid;
        this.data = data;
        this.services = services;
    }

    public void start() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "CotTasking.retry"));
        timer.scheduleWithFixedDelay(this::tick, 1, 1, TimeUnit.SECONDS);
    }

    public void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    public void send(Task task, TaskTransport.CommsRoute commsRoute) {
        Entry e = new Entry(task, commsRoute);
        synchronized (entries) {
            entries.put(task.id, e);
            trim();
        }
        // This is now each target's latest task.
        for (Target t : e.targets()) {
            Platform p = data.get(t.uid);
            if (p == null) continue;
            p.taskId = task.id;
            p.requested = true;   // UI only, until the platform replies
            services.platformChanged(t.uid);
        }
        transmit(e, task.targets);
    }

    /** From the transport. */
    public void onReply(TaskReply r) {
        if (!selfUid.equals(r.to)) return;
        Entry e;
        synchronized (entries) {
            e = entries.get(r.taskId);
        }
        if (e == null) return;
        Target t;
        synchronized (e.targets) {
            t = e.targets.get(r.from);
        }
        if (t == null) return;
        synchronized (t) {
            // Never backwards, never out of a terminal state (a late reply after TIMEOUT is taken).
            if (t.state != TaskState.TIMEOUT && (t.state.terminal || r.state.rank < t.state.rank))
                return;
            t.state = r.state;
            t.reason = r.reason;
        }
        // The platform says what its tasking is now; we only show it.
        Platform p = data.get(r.from);
        if (p == null || !r.taskId.equals(p.taskId)) return;
        p.requested = false;
        if (r.tasking != null) {
            p.tasking = TaskSchema.tasking(r.tasking);
            p.taskReason = p.tasking == Platform.Tasking.FAILED ? r.reason : "";
        }
        services.platformChanged(r.from);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        List<Entry> all;
        synchronized (entries) {
            all = new ArrayList<>(entries.values());
        }
        for (Entry e : all) {
            List<String> resend = new ArrayList<>();
            for (Target t : e.targets()) {
                synchronized (t) {
                    if (t.state != TaskState.SENT || now - t.lastSentMs < RETRY_MS) continue;
                    if (t.attempts >= MAX_ATTEMPTS || now > e.task.staleMs) {
                        t.state = TaskState.TIMEOUT;
                        t.reason = "no reply after " + t.attempts + " attempt(s)";
                    } else {
                        resend.add(t.uid);
                        continue;
                    }
                }
                giveUp(e, t);
            }
            if (!resend.isEmpty()) transmit(e, resend);
        }
    }

    /** Sends {@code e} (rebuilt, so its time is fresh) to {@code uids}. */
    private void transmit(Entry e, List<String> uids) {
        List<String> missing = transport.send(TaskSchema.toCot(e.task), uids, e.commsRoute);
        long now = System.currentTimeMillis();
        for (String uid : uids) {
            Target t;
            synchronized (e.targets) {
                t = e.targets.get(uid);
            }
            synchronized (t) {
                if (missing.contains(uid)) {
                    t.state = TaskState.UNREACHABLE;
                    t.reason = "not a contact";
                } else {
                    t.attempts++;
                    t.lastSentMs = now;
                    continue;
                }
            }
            giveUp(e, t);
        }
        Log.d(TAG, "sent " + e.task + " to " + uids + " via " + e.commsRoute);
    }

    private void trim() {
        Iterator<Entry> it = entries.values().iterator();
        while (entries.size() > KEEP && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    /**
     * No reply (timed out) or not a contact: stop showing REQUESTED, so the platform's own last
     * reported tasking shows again. Nothing else is changed locally.
     */
    private void giveUp(Entry e, Target t) {
        Platform p = data.get(t.uid);
        if (p == null || !e.task.id.equals(p.taskId) || !p.requested) return;
        p.requested = false;
        services.platformChanged(t.uid);
    }
}
