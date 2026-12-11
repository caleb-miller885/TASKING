package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.cot.event.CotPoint;
import com.atakmap.coremap.maps.time.CoordinatedTime;


/**
 * The wire format, and the only place it is defined (docs/SCHEMA.md). The same XML goes over mesh
 * and through a TAK Server: routing is Commo's job (it adds {@code <marti><dest/>} for server sends
 * and strips it on receipt), so nothing here depends on the path.
 *
 * <pre>
 * Task:  &lt;event uid="{id}" type="t-x-tsk" how="h-e" ... stale="{deadline}"&gt;
 *          &lt;detail&gt;&lt;__task id="{id}" command="start|stop" from="{taskerUid}" callsign=".."&gt;
 *                    &lt;to uid="{platformUid}"/&gt; ... one per target
 *                  &lt;/__task&gt;&lt;/detail&gt;
 * Reply: &lt;event uid="{id}.{platformUid}.{state}" type="y-a-r|y-c-s|y-c-f-r|y-c-f" ...&gt;
 *          &lt;detail&gt;&lt;__task id="{id}" to="{taskerUid}" from="{platformUid}" state=".." reason=".."
 *                  tasking="ready|executing|failed"/&gt;&lt;/detail&gt;
 * Advert (in the platform's SA):
 *          &lt;__taskable pipeline="running|paused|stopped" tasking="ready|executing|failed" reason=".."/&gt;
 * </pre>
 */
public final class TaskSchema {

    /** {@code t-} = tasking; {@code t-x-} = TAK extension branch. Never mapped by ATAK. */
    public static final String TASK_TYPE = "t-x-tsk";
    public static final String DETAIL = "__task";
    public static final String TASKABLE_DETAIL = "__taskable";
    public static final long DEFAULT_TTL_MS = 60_000;

    private TaskSchema() {
    }

    public static CotEvent toCot(Task t) {
        CoordinatedTime now = new CoordinatedTime();
        CotEvent e = event(t.id, TASK_TYPE, now,
                new CoordinatedTime(Math.max(t.staleMs, now.getMilliseconds() + 1000)));
        CotDetail task = new CotDetail(DETAIL);
        task.setAttribute("id", t.id);
        task.setAttribute("command", t.command.wire());
        task.setAttribute("from", t.from);
        task.setAttribute("callsign", t.fromCallsign);
        for (String uid : t.targets) {
            CotDetail to = new CotDetail("to");
            to.setAttribute("uid", uid);
            task.addChild(to);
        }
        e.getDetail().addChild(task);
        return e;
    }

    /** The reply in {@code e}, or null if it is not a task reply. */
    public static TaskReply parseReply(CotEvent e) {
        if (e == null) return null;
        TaskState state = TaskState.fromCotType(e.getType());
        if (state == null) return null;
        CotDetail d = detail(e);
        if (d == null || d.getAttribute("id") == null || d.getAttribute("from") == null) return null;
        return new TaskReply(d.getAttribute("id"), attr(d, "to", ""), d.getAttribute("from"),
                state, d.getAttribute("reason"), d.getAttribute("tasking"));
    }

    /** {@code pipeline="running|paused|stopped"}; anything else is STOPPED. */
    public static Platform.Pipeline pipeline(String s) {
        if ("running".equalsIgnoreCase(s)) return Platform.Pipeline.RUNNING;
        if ("paused".equalsIgnoreCase(s)) return Platform.Pipeline.PAUSED;
        return Platform.Pipeline.STOPPED;
    }

    /** {@code tasking="ready|executing|failed"}; anything else is READY. */
    public static Platform.Tasking tasking(String s) {
        if ("executing".equalsIgnoreCase(s)) return Platform.Tasking.EXECUTING;
        if ("failed".equalsIgnoreCase(s)) return Platform.Tasking.FAILED;
        return Platform.Tasking.READY;
    }

    private static CotEvent event(String uid, String type, CoordinatedTime now, CoordinatedTime stale) {
        CotEvent e = new CotEvent();
        e.setVersion("2.0");
        e.setUID(uid);
        e.setType(type);
        e.setHow("h-e");
        e.setTime(now);
        e.setStart(now);
        e.setStale(stale);
        e.setPoint(CotPoint.ZERO);
        e.setDetail(new CotDetail("detail"));
        return e;
    }

    private static CotDetail detail(CotEvent e) {
        CotDetail detail = e.getDetail();
        return detail == null ? null : detail.getFirstChildByName(0, DETAIL);
    }

    private static String attr(CotDetail d, String name, String def) {
        String v = d.getAttribute(name);
        return v == null ? def : v;
    }
}
