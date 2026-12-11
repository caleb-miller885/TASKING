package com.atakmap.android.cottasking.plugin.Services;

/** One platform's answer to a task. */
public final class TaskReply {
    public final String taskId;
    /** Tasker UID. */
    public final String to;
    /** Platform UID. */
    public final String from;
    public final TaskState state;
    /** Why (rejected / failed) or a note (complete). May be empty. */
    public final String reason;
    /** The platform's tasking state now: "ready", "executing", "failed"; null if not given. */
    public final String tasking;

    public TaskReply(String taskId, String to, String from, TaskState state, String reason,
            String tasking) {
        if (state.cotType == null) throw new IllegalArgumentException(state + " is not sent on the wire");
        this.taskId = taskId;
        this.to = to;
        this.from = from;
        this.state = state;
        this.reason = reason == null ? "" : reason;
        this.tasking = tasking;
    }
}
