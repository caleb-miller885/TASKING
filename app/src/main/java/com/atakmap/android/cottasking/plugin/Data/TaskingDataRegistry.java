package com.atakmap.android.cottasking.plugin.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every taskable platform, by uid: the services write it, the UI draws from it. A platform stays
 * listed once seen, even after ATAK deletes its marker. UI thread only.
 */
public final class TaskingDataRegistry {

    private final Map<String, Platform> platforms = new LinkedHashMap<>();

    /** From a platform's SA, the ground truth: adds it, or updates it. */
    public void put(Platform p) {
        Platform existing = platforms.get(p.uid);
        if (existing == null) {
            platforms.put(p.uid, p);
            return;
        }
        existing.callsign = p.callsign;
        existing.pipeline = p.pipeline;
        existing.tasking = p.tasking;
        existing.taskReason = p.taskReason;
    }

    /** The platform, or null if it isn't known. */
    public Platform get(String uid) {
        return platforms.get(uid);
    }

    /** In the order platforms were first seen. */
    public List<Platform> all() {
        return new ArrayList<>(platforms.values());
    }

    public void clear() {
        platforms.clear();
    }
}
