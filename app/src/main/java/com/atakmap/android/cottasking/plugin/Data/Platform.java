package com.atakmap.android.cottasking.plugin.Data;

/** One taskable platform. */
public final class Platform {

    /** CONNECTED: SA arriving. STALE: ATAK marked it stale. DISCONNECTED: ATAK deleted it. */
    public enum Connection { CONNECTED, STALE, DISCONNECTED }

    /** As the platform reports it in its SA. */
    public enum Pipeline { RUNNING, PAUSED, STOPPED }

    /** As the platform reports it, in its SA or in a task reply. */
    public enum Tasking { READY, EXECUTING, FAILED }

    public final String uid;
    public String callsign;
    public Connection connection = Connection.CONNECTED;
    public Pipeline pipeline;
    public Tasking tasking;
    /** Why tasking FAILED, or "". */
    public String taskReason;
    /**
     * UI only, never sent: we sent {@link #taskId} and the platform hasn't replied yet. The
     * pane shows REQUESTED while it is set. Cleared by its reply (or when it times out).
     */
    public boolean requested;
    /** The task this UI last sent, so a late reply to an older one is ignored. */
    public String taskId;

    public Platform(String uid, String callsign, Pipeline pipeline, Tasking tasking,
            String taskReason) {
        this.uid = uid;
        this.callsign = callsign;
        this.pipeline = pipeline;
        this.tasking = tasking;
        this.taskReason = taskReason;
    }
}
