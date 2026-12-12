package com.atakmap.android.cottasking.plugin.Services;

import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.coremap.cot.event.CotDetail;
import com.atakmap.coremap.cot.event.CotEvent;
import com.atakmap.coremap.cot.event.CotPoint;
import com.atakmap.coremap.maps.time.CoordinatedTime;

/**
 * The wire format, and the only place it is defined (docs/SCHEMA.md). The same XML goes over mesh
 * and through a TAK Server: Commo adds {@code <marti><dest/>} for server sends and strips it on
 * receipt.
 *
 * <pre>
 * Task:  &lt;event uid="{id}" type="t-x-tsk" how="h-e" ... stale="{deadline}"&gt;
 *          &lt;detail&gt;&lt;__task id="{id}" command="start|stop" from="{taskerUid}" callsign=".."&gt;
 *                    &lt;to uid="{platformUid}"/&gt;&lt;/__task&gt;&lt;/detail&gt;
 * Reply: &lt;event uid="{id}.{platformUid}.{state}" type="y-a-r|y-c-s|y-c-f-r|y-c-f" ...&gt;
 *          &lt;detail&gt;&lt;__task id="{id}" to="{taskerUid}" from="{platformUid}" state=".." reason=".."
 *                  tasking="ready|executing|failed"/&gt;&lt;/detail&gt;
 * Advert (in the platform's SA):
 *          &lt;__taskable pipeline="running|paused|stopped" tasking="ready|executing|failed" reason=".."/&gt;
 * </pre>
 */
final class TaskSchema {

    /** {@code t-} = tasking; {@code t-x-} = TAK extension branch. Never mapped by ATAK. */
    private static final String TASK_TYPE = "t-x-tsk";
    private static final String DETAIL = "__task";
    static final String TASKABLE_DETAIL = "__taskable";
    /** A platform must not act on a task older than this. */
    private static final int TTL_S = 60;

    // Reply types: the CoT y- tree. ATAK makes no map items from them.
    static final String RECEIVED = "y-a-r";
    static final String COMPLETE = "y-c-s";
    static final String REJECTED = "y-c-f-r";
    static final String FAILED = "y-c-f";

    private TaskSchema() {
    }

    /** @param command "start" or "stop" */
    static CotEvent task(String id, String command, String platformUid, String fromUid,
            String fromCallsign) {
        CotDetail to = new CotDetail("to");
        to.setAttribute("uid", platformUid);
        CotDetail task = new CotDetail(DETAIL);
        task.setAttribute("id", id);
        task.setAttribute("command", command);
        task.setAttribute("from", fromUid);
        task.setAttribute("callsign", fromCallsign);
        task.addChild(to);
        CotDetail detail = new CotDetail("detail");
        detail.addChild(task);

        CoordinatedTime now = new CoordinatedTime();
        CotEvent e = new CotEvent();
        e.setVersion("2.0");
        e.setUID(id);
        e.setType(TASK_TYPE);
        e.setHow("h-e");
        e.setTime(now);
        e.setStart(now);
        e.setStale(now.addSeconds(TTL_S));
        e.setPoint(CotPoint.ZERO);
        e.setDetail(detail);
        return e;
    }

    /** The {@code <__task>} of a task reply, or null if {@code e} isn't one. */
    static CotDetail reply(CotEvent e) {
        String type = e == null ? null : e.getType();
        if (!RECEIVED.equals(type) && !COMPLETE.equals(type) && !REJECTED.equals(type)
                && !FAILED.equals(type))
            return null;
        CotDetail detail = e.getDetail();
        return detail == null ? null : detail.getFirstChildByName(0, DETAIL);
    }

    /** {@code pipeline="running|paused|stopped"}; anything else is STOPPED. */
    static Platform.Pipeline pipeline(String s) {
        if ("running".equalsIgnoreCase(s)) return Platform.Pipeline.RUNNING;
        if ("paused".equalsIgnoreCase(s)) return Platform.Pipeline.PAUSED;
        return Platform.Pipeline.STOPPED;
    }

    /** {@code tasking="ready|executing|failed"}; anything else is READY. */
    static Platform.Tasking tasking(String s) {
        if ("executing".equalsIgnoreCase(s)) return Platform.Tasking.EXECUTING;
        if ("failed".equalsIgnoreCase(s)) return Platform.Tasking.FAILED;
        return Platform.Tasking.READY;
    }
}
