package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.cot.event.CotPoint;
import com.atakmap.coremap.maps.time.CoordinatedTime;

import java.util.EnumSet;

/**
 * The wire format, and the only place it is defined (docs/SCHEMA.md). Tasks, replies and the PLI
 * all carry {@code <Tasking>}, addressed by callsign. The same XML goes over mesh and through a TAK
 * Server: Commo adds {@code <marti><dest/>} for server sends and strips it on receipt.
 *
 * <pre>
 * Task:  &lt;event uid="{task_uid}" type="t-x-tsk" how="h-e" ... stale="{deadline}"&gt;
 *          &lt;detail&gt;&lt;Tasking type="START_PIPELINE|STOP_PIPELINE|SET_PRESET" task_uid=".."
 *                    dest="{platform callsign}" parent="{tasker callsign}" [preset_uid=".."]/&gt;
 * Reply: &lt;event uid="{task_uid}.{new_status}" type="y-a-r|y-c-f-r|y-c-s|y-c-f" ...&gt;
 *          &lt;detail&gt;&lt;Tasking type=".." task_uid=".." dest="{tasker callsign}"
 *                    parent="{platform callsign}" reason=".."
 *                    new_status="accepted|in_progress|rejected|completed_success|completed_failed"/&gt;
 * PLI (the platform's SA):
 *          &lt;status battery="85"/&gt;   (ATAK's own; read from the marker)
 *          &lt;Tasking pipelineStatus="running|paused|stopped" capabilities="PIPELINE_CONTROL,ISR"&gt;
 *            &lt;task name=".." status=".."/&gt;
 *            &lt;presets active_uid=".." active_name=".."&gt;&lt;preset uid=".." name=".."/&gt;...&lt;/presets&gt;
 *          &lt;/Tasking&gt;
 * </pre>
 * Task and reply types are never mapped by ATAK, so they reach a CoT listener and never the PLI's
 * detail handler.
 */
public final class TaskSchema {

    /** The detail tasks, replies and the PLI all carry. */
    public static final String TASKING_DETAIL = "Tasking";

    public static final String START_PIPELINE = "START_PIPELINE";
    public static final String STOP_PIPELINE = "STOP_PIPELINE";
    public static final String SET_PRESET = "SET_PRESET";

    /** {@code t-} = tasking; {@code t-x-} = TAK extension branch. */
    private static final String TASK_TYPE = "t-x-tsk";
    /** A platform must not act on a task older than this. */
    private static final int TTL_S = 60;

    private TaskSchema() {
    }

    /**
     * @param type      START_PIPELINE, STOP_PIPELINE or SET_PRESET
     * @param presetUid for SET_PRESET, the preset to make active; else null
     */
    public static CotEvent task(String taskUid, String type, String presetUid, String platformCallsign,
            String taskerCallsign) {
        CotDetail t = new CotDetail(TASKING_DETAIL);
        t.setAttribute("type", type);
        t.setAttribute("task_uid", taskUid);
        t.setAttribute("dest", platformCallsign);
        t.setAttribute("parent", taskerCallsign);
        if (presetUid != null) t.setAttribute("preset_uid", presetUid);
        CotDetail detail = new CotDetail("detail");
        detail.addChild(t);

        CoordinatedTime now = new CoordinatedTime();
        CotEvent e = new CotEvent();
        e.setVersion("2.0");
        e.setUID(taskUid);
        e.setType(TASK_TYPE);
        e.setHow("h-e");
        e.setTime(now);
        e.setStart(now);
        e.setStale(now.addSeconds(TTL_S));
        e.setPoint(CotPoint.ZERO);
        e.setDetail(detail);
        return e;
    }

    /** The {@code <Tasking>} of a task reply, or null if {@code e} isn't one. */
    public static CotDetail reply(CotEvent e) {
        CotDetail detail = e == null ? null : e.getDetail();
        CotDetail t = detail == null ? null : detail.getFirstChildByName(0, TASKING_DETAIL);
        return t != null && t.getAttribute("task_uid") != null
                && state(t.getAttribute("new_status")) != null ? t : null;
    }

    /** The task state a reply's {@code new_status} stands for, or null if it isn't one. */
    public static Platform.TaskState state(String newStatus) {
        if (newStatus == null) return null;
        switch (newStatus.toLowerCase(java.util.Locale.US)) {
            case "accepted": return Platform.TaskState.ACCEPTED;
            case "in_progress": return Platform.TaskState.IN_PROGRESS;
            case "rejected": return Platform.TaskState.REJECTED;
            case "completed_success": case "completed": return Platform.TaskState.COMPLETED_SUCCESS;
            case "completed_failed": case "failed": return Platform.TaskState.COMPLETED_FAILED;
            default: return null;
        }
    }

    /** A platform from the {@code <Tasking>} of its SA. Missing parts read as empty. */
    public static Platform platform(String uid, String callsign, CotDetail tasking) {
        Platform p = new Platform(uid, callsign);
        p.pipelineStatus = pipelineStatus(tasking.getAttribute("pipelineStatus"));
        String caps = tasking.getAttribute("capabilities");
        p.capabilities = capabilities(caps != null ? caps : tasking.getAttribute("Capabilities"));

        CotDetail task = tasking.getFirstChildByName(0, "task");
        if (task != null) {
            p.taskName = attr(task, "name");
            p.taskStatus = attr(task, "status");
        }

        CotDetail presets = tasking.getFirstChildByName(0, "presets");
        if (presets != null) {
            p.activePresetUid = attr(presets, "active_uid");
            p.activePresetName = attr(presets, "active_name");
            for (CotDetail c : presets.getChildrenByName("preset")) {
                String presetUid = attr(c, "uid");
                if (presetUid.isEmpty()) continue;
                String name = attr(c, "name");
                p.presets.add(new Platform.Preset(presetUid, name.isEmpty() ? presetUid : name));
            }
        }
        return p;
    }

    /** {@code pipelineStatus="running|paused|stopped"}; anything else is STOPPED. */
    private static Platform.PipelineStatus pipelineStatus(String s) {
        if ("running".equalsIgnoreCase(s)) return Platform.PipelineStatus.RUNNING;
        if ("paused".equalsIgnoreCase(s)) return Platform.PipelineStatus.PAUSED;
        return Platform.PipelineStatus.STOPPED;
    }

    /** Comma or space separated; unknown names are ignored. */
    private static EnumSet<Platform.Capability> capabilities(String s) {
        EnumSet<Platform.Capability> set = EnumSet.noneOf(Platform.Capability.class);
        if (s == null) return set;
        for (String name : s.split("[,\\s]+")) {
            for (Platform.Capability c : Platform.Capability.values())
                if (c.name().equalsIgnoreCase(name.trim())) set.add(c);
        }
        return set;
    }

    private static String attr(CotDetail d, String name) {
        String v = d.getAttribute(name);
        return v == null ? "" : v.trim();
    }
}
