package com.atakmap.android.cottasking.plugin.Data;

/** One taskable platform. UI thread only. */
public final class Platform {

    /** CONNECTED: SA arriving. STALE: ATAK marked it stale. DISCONNECTED: stale too long, or deleted. */
    public enum Connection { CONNECTED, STALE, DISCONNECTED }

    /** As the platform reports it in its SA. */
    public enum Pipeline { RUNNING, PAUSED, STOPPED }

    /** As the platform reports it, in its SA or in a task reply. */
    public enum Tasking { READY, EXECUTING, FAILED }

    public final String uid;
    public String callsign;
    public Pipeline pipeline;
    public Tasking tasking;
    /** Why tasking FAILED, from its SA, or "". */
    public String taskReason;

    /** The last command we sent it, "start" or "stop", or null. */
    public String command;
    /** The id of the task we are waiting on, or null. Only its replies are applied. */
    public String taskId;
    /** We sent {@link #taskId} and it hasn't replied: the pane says so. */
    public boolean requested;
    /**
     * What went wrong with our last task ("No reply to start", "Rejected stop: ..."), or "". No
     * reply doesn't mean it didn't act. Cleared by the next task.
     */
    public String problem = "";

    public Platform(String uid, String callsign, Pipeline pipeline, Tasking tasking,
            String taskReason) {
        this.uid = uid;
        this.callsign = callsign;
        this.pipeline = pipeline;
        this.tasking = tasking;
        this.taskReason = taskReason;
    }
}
