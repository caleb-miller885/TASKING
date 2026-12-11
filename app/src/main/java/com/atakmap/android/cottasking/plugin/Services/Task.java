package com.atakmap.android.cottasking.plugin.Services;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** One start or stop command, to one or more platforms. Immutable. Wire form: {@link TaskSchema}. */
public final class Task {

    public enum Command {
        START, STOP;

        public String wire() {
            return name().toLowerCase();
        }
    }

    public final String id;
    public final Command command;
    /** Platform UIDs (contacts) this task is for. */
    public final List<String> targets;
    /** Tasker UID, where replies go. */
    public final String from;
    public final String fromCallsign;
    /** Wall-clock time after which a platform must not act on it. */
    public final long staleMs;

    public Task(String id, Command command, List<String> targets, String from,
            String fromCallsign, long staleMs) {
        if (command == null) throw new IllegalArgumentException("command required");
        if (targets == null || targets.isEmpty()) throw new IllegalArgumentException("targets required");
        if (from == null || from.isEmpty()) throw new IllegalArgumentException("tasker uid required");
        this.id = id == null ? UUID.randomUUID().toString() : id;
        this.command = command;
        this.targets = Collections.unmodifiableList(new ArrayList<>(targets));
        this.from = from;
        this.fromCallsign = fromCallsign == null ? "" : fromCallsign;
        this.staleMs = staleMs;
    }

    /** A new task from {@code from}, stale after the default TTL. */
    public static Task create(Command command, List<String> targets, String from, String callsign) {
        return new Task(null, command, targets, from, callsign,
                System.currentTimeMillis() + TaskSchema.DEFAULT_TTL_MS);
    }

    @Override
    public String toString() {
        return command + " -> " + targets + " [" + id + "]";
    }
}
