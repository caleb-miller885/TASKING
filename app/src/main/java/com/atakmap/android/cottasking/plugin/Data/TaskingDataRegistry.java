package com.atakmap.android.cottasking.plugin.Data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shared state: every taskable platform and every spot report they sent, keyed by uid.
 * Passed to both the services (which write it) and the UI (which draws from it), so the UI
 * never searches the map.
 *
 * {@link #put} adds a platform from its SA, or updates it if already there. Other changes are
 * made on the object from {@link #get} / {@link #getSpotrep}. Data only: telling the UI is the
 * services' job.
 */
public final class TaskingDataRegistry {

    private final Map<String, Platform> platforms = new LinkedHashMap<>();
    private final Map<String, Spotrep> spotreps = new LinkedHashMap<>();

    /** From a platform's SA, the ground truth: adds it, or updates it. */
    public synchronized void put(Platform p) {
        Platform existing = platforms.get(p.uid);
        if (existing == null) {
            platforms.put(p.uid, p);
            return;
        }
        existing.callsign = p.callsign;
        existing.pipeline = p.pipeline;
        existing.connection = Platform.Connection.CONNECTED;
        existing.tasking = p.tasking;
        existing.taskReason = p.taskReason;
    }

    /** The platform, or null if it isn't known. */
    public synchronized Platform get(String uid) {
        return platforms.get(uid);
    }

    /** In the order platforms were first seen. */
    public synchronized List<Platform> all() {
        return new ArrayList<>(platforms.values());
    }

    // ── Spot reports ─────────────────────────────────────────────────────────

    /** Adds a spot report, if it isn't already there. */
    public synchronized void putSpotrep(Spotrep s) {
        if (!spotreps.containsKey(s.uid)) spotreps.put(s.uid, s);
    }

    /** The spot report, or null if it isn't known. */
    public synchronized Spotrep getSpotrep(String uid) {
        return spotreps.get(uid);
    }

    public synchronized void removeSpotrep(String uid) {
        spotreps.remove(uid);
    }

    /** Newest first. */
    public synchronized List<Spotrep> spotreps() {
        List<Spotrep> out = new ArrayList<>(spotreps.values());
        Collections.reverse(out);
        return out;
    }

    public synchronized void clear() {
        platforms.clear();
        spotreps.clear();
    }
}
