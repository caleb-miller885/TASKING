package com.atakmap.android.cottasking.plugin.Services;

/**
 * Where a task stands for one platform. The on-wire states are standard CoT reply types (the
 * {@code y-} tree, as used by ATAK's own TaskCotReceiver); ATAK never makes map items from
 * {@code y-} events, so replies reach the plugin's listener without leaving markers. SENT, TIMEOUT
 * and UNREACHABLE are local only.
 */
public enum TaskState {
    /** Local: sent, waiting for the platform to say it has it. */
    SENT(null, 0, false),
    /** The platform has the task ("picked up"). Sent before it acts. */
    RECEIVED("y-a-r", 1, false),
    /** Done: the pipeline is now in the commanded state. */
    COMPLETE("y-c-s", 2, true),
    /** Not done, by choice (stale task...). */
    REJECTED("y-c-f-r", 2, true),
    /** Tried and failed. */
    FAILED("y-c-f", 2, true),
    /** Local: no reply after every retry. */
    TIMEOUT(null, 2, true),
    /** Local: the platform is not a contact, so nothing could be sent to it. */
    UNREACHABLE(null, 2, true);

    /** CoT event type on the wire, or null for local-only states. */
    public final String cotType;
    /** Ordering, so a late or re-ordered reply never moves a task backwards. */
    final int rank;
    public final boolean terminal;

    TaskState(String cotType, int rank, boolean terminal) {
        this.cotType = cotType;
        this.rank = rank;
        this.terminal = terminal;
    }

    /** The state a reply type stands for, or null if it is not a task reply. */
    public static TaskState fromCotType(String type) {
        if (type == null) return null;
        for (TaskState s : values())
            if (type.equals(s.cotType)) return s;
        return null;
    }
}
