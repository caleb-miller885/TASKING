package com.atakmap.android.cottasking.plugin.Data;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** One taskable platform. UI thread only. */
public final class Platform {

    /** CONNECTED: SA arriving. STALE: ATAK marked it stale. DISCONNECTED: ATAK took it off the map. */
    public enum Connection { CONNECTED, STALE, DISCONNECTED }

    /** As the platform reports it in its SA. */
    public enum PipelineStatus { RUNNING, PAUSED, STOPPED }

    /** What a platform says it can do. PIPELINE_CONTROL: it takes start/stop. */
    public enum Capability { PIPELINE_CONTROL, ISR }

    /**
     * Our last task to it (start, stop, preset), the same for every kind:
     * <pre>
     * quick: REQUESTED → COMPLETED_SUCCESS | COMPLETED_FAILED | REJECTED
     * long:  REQUESTED → ACCEPTED → IN_PROGRESS → COMPLETED_SUCCESS | COMPLETED_FAILED
     *                  → REJECTED
     * </pre>
     * FAILED is ours: no reply to any try (it may still have acted), or it couldn't be sent.
     */
    public enum TaskState {
        REQUESTED, ACCEPTED, IN_PROGRESS, REJECTED, COMPLETED_SUCCESS, COMPLETED_FAILED, FAILED;

        /** The platform still owes a final reply. */
        public boolean underWay() {
            return this == REQUESTED || this == ACCEPTED || this == IN_PROGRESS;
        }

        /** It went wrong. */
        public boolean bad() {
            return this == REJECTED || this == COMPLETED_FAILED || this == FAILED;
        }
    }

    /** One of the platform's presets. */
    public static final class Preset {
        public final String uid, name;

        public Preset(String uid, String name) {
            this.uid = uid;
            this.name = name;
        }
    }

    public final String uid;

    // From its SA (<Tasking>), the ground truth: see TaskingDataRegistry.put
    public String callsign;
    public PipelineStatus pipelineStatus = PipelineStatus.STOPPED;
    public EnumSet<Capability> capabilities = EnumSet.noneOf(Capability.class);
    /** Its active task as it reports it, or "" for none. */
    public String taskName = "", taskStatus = "";
    public List<Preset> presets = new ArrayList<>();
    /** The active preset, or "". */
    public String activePresetUid = "", activePresetName = "";

    // Ours
    /** What we last asked of it, for the pane: "Start", "Stop" or "Preset {name}"; or null. */
    public String command;
    /** The id of the task we are waiting on, or null. Only its replies are applied. */
    public String taskId;
    /** Where our last task is, or null if we haven't tasked it. Kept until the next task. */
    public TaskState taskState;
    /** Why we marked it FAILED, for the pane; else "". Never from the platform. */
    public String failReason = "";

    public Platform(String uid, String callsign) {
        this.uid = uid;
        this.callsign = callsign;
    }

    /** Takes everything its SA says from {@code sa}; keeps our own task state. */
    void updateFrom(Platform sa) {
        callsign = sa.callsign;
        pipelineStatus = sa.pipelineStatus;
        capabilities = sa.capabilities;
        taskName = sa.taskName;
        taskStatus = sa.taskStatus;
        presets = sa.presets;
        activePresetUid = sa.activePresetUid;
        activePresetName = sa.activePresetName;
    }
}
