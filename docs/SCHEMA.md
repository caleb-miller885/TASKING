# CoT Tasking wire schema (v4: <Tasking> by callsign)

One schema for both transports. Tasks, replies and each platform's PLI all carry a `<Tasking>`
element, identical over mesh radios and through a TAK Server; tasks and replies are addressed by
callsign. A server send also carries `<marti><dest callsign="..."/></marti>`: ATAK's comms library
adds and strips it for the tasker, and a non-ATAK platform adds it itself when it replies through a
server. Callsigns must therefore be unique (a TAK Server limit).

## Task (tasker → platform)

```xml
<event version="2.0" uid="{task_uid}" type="t-x-tsk" how="h-e" time="..." start="..." stale="{deadline}">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail>
    <Tasking type="START_PIPELINE" task_uid="{uuid}" dest="{platform callsign}" parent="{tasker callsign}"/>
  </detail>
</event>
```

| type             | extra attributes | |
|------------------|------------------|-|
| `START_PIPELINE` |                  | only sent to platforms with `PIPELINE_CONTROL` |
| `STOP_PIPELINE`  |                  | only sent to platforms with `PIPELINE_CONTROL` |
| `SET_PRESET`     | `preset_uid`     | one of the platform's `<preset uid>` |

- The plugin sends each platform its own task. A resend is the same event: same `task_uid`,
  `time` and `stale`.
- `stale` is a deadline: a platform must not act on the task after it (TTL 60 s).

## Reply (platform → tasker)

```xml
<event version="2.0" uid="{task_uid}.{new_status}" type="{y-…}" how="h-e" time start stale="+60s">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail>
    <Tasking type="START_PIPELINE" task_uid="{uuid}" dest="{tasker callsign}" parent="{platform callsign}"
             new_status="completed_success" reason="started"/>
  </detail>
</event>
```

`type` and `task_uid` are the task's; `dest` and `parent` are swapped. The tasker matches replies on
`task_uid` and reads `new_status`; the event type just keeps it out of ATAK's map.

| new_status          | event type | meaning |
|---------------------|------------|---------|
| `accepted`          | `y-a-r`    | a long task: taken on |
| `in_progress`       | `y-a-p`    | a long task: under way |
| `rejected`          | `y-c-f-r`  | not acted on (`stale`, `superseded`, `not an allowed tasker`, `unknown preset`) |
| `completed_success` | `y-c-s`    | done (`reason`: started / stopped / already running / already stopped / preset set / already active) |
| `completed_failed`  | `y-c-f`    | tried and failed (`reason` says why) |

(`completed` and `failed` are also read, as `completed_success` and `completed_failed`.)

Every task shows the same states on the tasker:

```
quick:  REQUESTED ──► COMPLETED_SUCCESS | COMPLETED_FAILED | REJECTED
long:   REQUESTED ──► ACCEPTED ──► IN_PROGRESS ──► COMPLETED_SUCCESS | COMPLETED_FAILED
                  └─► REJECTED
```

REQUESTED (sent, no reply yet) and FAILED (no reply to any try, or not a contact so nothing was
sent) are the tasker's own and never sent. FAILED with no reply doesn't mean the platform didn't
act: the reply may be what was lost.

## PLI (each platform's own SA)

```xml
<contact callsign="DRONE-1" endpoint="10.0.0.7:4243:tcp"/>   <!-- mesh: own IP; "*:-1:stcp" via a TAK Server -->
<__group name="Cyan" role="Team Member"/>                <!-- a team member: see below -->
<status battery="85"/>                                   <!-- ATAK's own battery detail, percent -->
<Tasking pipelineStatus="running|paused|stopped" capabilities="PIPELINE_CONTROL,ISR">
  <task name="Area survey" status="executing"/>          <!-- the active task; omit if none -->
  <presets active_uid="wide" active_name="Wide area">
    <preset uid="narrow" name="Narrow FOV"/>
    <preset uid="wide" name="Wide area"/>
  </presets>
</Tasking>
```

- `<Tasking>` puts the platform in the tasking pane. `pipelineStatus` is `running`, `paused` or
  `stopped` (anything else reads as stopped). Only start and stop are commands; a platform may
  report `paused` on its own.
- `capabilities` (`Capabilities` is also read): comma or space separated. `PIPELINE_CONTROL`: it
  takes start/stop, so it can be ticked. `ISR`: shown only. Unknown names are ignored.
- `<task status>` is free text, shown as sent; one containing "fail", "error" or "abort" is shown
  red.
- `<presets>`: the operator picks from the `<preset>` list; the active one is `active_uid`
  (`active_name` is shown). Send SA as soon as it changes.
- Battery is ATAK's standard `<status battery>`: ATAK puts it on the platform's marker and the pane
  reads it from there (≤ 20 % red, ≤ 40 % amber).

The SA is the ground truth. Connection is not in it: a tasker reads it from ATAK's marker for the
platform, which ATAK flags stale when the SA stops (STALE), clears when it comes back (CONNECTED),
and in time deletes (DISCONNECTED; also shown after the plugin's "Disconnected after" setting).
Carry `<__group name role>` so ATAK treats the platform as a team member.

`<contact endpoint>` makes the platform a contact (type `a-f-*` only). Over the mesh it must be
the platform's own reachable `IP:PORT:tcp`, as ATAK's own SA is: ATAK's contact list rejects a
`*` host except in the server-only form `*:-1:stcp` (`NetConnectString.parseConnectString`).
That lets it be sent to directly.

## Platform rules

1. Act only on a task whose `dest` is your callsign.
2. A quick task: reply once, when it is done. A long task: reply `accepted` as soon as you take it
   on, `in_progress` when it starts, and `completed_success` or `completed_failed` when it ends.
3. De-duplicate on `task_uid`. For a task already seen, send your latest reply again and do nothing
   else.
4. Reply `rejected` with reason `stale` if now > `stale`, or `superseded` if `time` is earlier than
   that of a task you already acted on from the same tasker (a delayed start must not undo a newer
   stop).
5. Commands are idempotent: start when running, stop when stopped, or the preset already active
   is `completed_success` ("already …"). A preset uid you don't have is `rejected` `unknown preset`.
6. Always send the final reply (the tasker waits for it), then your PLI straight away.
7. Address replies to the task's `parent`. Through a server, add
   `<marti><dest callsign="{parent}"/></marti>`.

## Delivery

The tasker sends a task and waits 10 s. With no reply it sends it again, up to 3 tries 10 s apart,
then marks it FAILED ("no reply, it may still have acted"). Any reply ends the resends; after that
the tasker just shows each reply as it comes, and relies on the platform to send the final one. A
new task to a platform replaces the one being resent (so the pane holds a preset change while one
is REQUESTED).

## Spot reports (platform → tasker)

The platform sends these the standard ATAK way; ATAK does all the receiving and importing.

1. **The marker**, unicast to the tasker (or broadcast), with a link to the platform:
   ```xml
   <event uid="{spotrepUid}" type="a-h-G" how="m-g" time start stale="{+24h}">
     <point .../>
     <detail>
       <contact callsign="SPOT 1234"/>
       <link uid="{platformUid}" relation="p-p" type="{platform's CoT type}" parent_callsign="DRONE-1"/>
       <remarks>what was seen</remarks>
     </detail>
   </event>
   ```
   ATAK sets the marker's `parent_uid` from `<link>`; the plugin lists the marker under that
   platform. Use a long `stale`: ATAK deletes stale non-atom markers at once and stale atoms
   after 5 min, and a deleted marker leaves the Spotreps tab.
2. **The data package** (`b-f-t-r`, see the data package notes), containing the same marker CoT
   and its imagery, with the manifest ATAK itself uses to send a marker with attachments:
   ```xml
   <MissionPackageManifest version="2">
     <Configuration>
       <Parameter name="uid" value="{spotrepUid}"/>      <!-- the marker's uid, as ATAK does -->
       <Parameter name="name" value="SPOT 1234"/>
       <Parameter name="onReceiveAction" value="com.atakmap.android.attachment.ATTACHMENT_RECEIVED"/>
       <Parameter name="callsign" value="SPOT 1234"/>
     </Configuration>
     <Contents>
       <Content ignore="false" zipEntry="{spotrepUid}/spot.cot"/>
       <Content ignore="false" zipEntry="{spotrepUid}/image.jpg">
         <Parameter name="uid" value="{spotrepUid}"/>
       </Content>
     </Contents>
   </MissionPackageManifest>
   ```
   ATAK imports the marker, files the image under `attachments/{spotrepUid}/`, shows its usual
   "attachment received" notification and broadcasts `ATTACHMENT_RECEIVED`, on which the plugin
   picks up the imagery. The package `uid` is the marker's uid, exactly as in the packages ATAK
   itself sends for "send marker with attachments" (`AttachmentBroadcastReceiver.sendAttachment`).

