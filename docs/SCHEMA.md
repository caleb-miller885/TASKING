# CoT Tasking wire schema (v2: start/stop)

One schema for both transports. The `<__task>` element is identical over mesh radios and through a
TAK Server. A server send also carries `<marti><dest uid="..."/></marti>`: ATAK's comms library
adds and strips it for you, and a non-ATAK platform adds it itself when it replies through a server.

## Task (tasker → platform)

```xml
<event version="2.0" uid="{taskId}" type="t-x-tsk" how="h-e" time="..." start="..." stale="{deadline}">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail>
    <__task id="{taskId}" command="start|stop" from="{taskerUid}" callsign="{taskerCallsign}">
      <to uid="{platformUid}"/>   <!-- the plugin sends one; platforms accept several -->
    </__task>
  </detail>
</event>
```

- The plugin sends each ticked platform its own task.
- `taskId` (a UUID) is the event uid and `__task@id`. A resend is the same event: same id, `time` and `stale`.
- `stale` is a deadline: a platform must not act on the task after it (default TTL 60 s).

## Reply (each platform → tasker)

```xml
<event version="2.0" uid="{taskId}.{platformUid}.{state}" type="{y-…}" how="h-e" time start stale="+60s">
  <point lat="0" lon="0" hae="9999999" ce="9999999" le="9999999"/>
  <detail><__task id="{taskId}" to="{taskerUid}" from="{platformUid}" state="COMPLETE" reason="started"
                  tasking="ready"/></detail>
</event>
```

| state    | type      | meaning |
|----------|-----------|---------|
| RECEIVED | `y-a-r`   | picked up; sent before acting |
| COMPLETE | `y-c-s`   | pipeline is now in the commanded state (`reason`: started / stopped / already running / already stopped) |
| REJECTED | `y-c-f-r` | not acted on (`stale`, `superseded`, `not an allowed tasker`) |
| FAILED   | `y-c-f`   | start/stop threw (`reason` says why) |

`tasking` is the platform's tasking state as of this reply (`ready` / `executing` / `failed`),
the same value its SA carries. The tasker shows it as is: replies and SA both drive the tasking
light, and the tasker never works it out itself. The only local state is "requested" (sent, no
reply yet), which is never sent anywhere.

## Advert (in each platform's own SA)

```xml
<contact callsign="DRONE-1" endpoint="10.0.0.7:4243:tcp"/>   <!-- mesh: own IP; "*:-1:stcp" via a TAK Server -->
<__group name="Cyan" role="Team Member"/>                <!-- a team member: see below -->
<__taskable pipeline="running|paused|stopped" tasking="ready|executing|failed" reason="..."/>
```

`pipeline` is `running`, `paused` or `stopped` (anything else reads as stopped). Only start and
stop are commands; a platform may report `paused` on its own.

`tasking` is the platform's own state: `ready`, `executing` (working on a task, from any tasker)
or `failed` (with `reason`). The SA is the ground truth: a tasker shows a local REQUESTED from
sending until the platform's first reply, then follows replies and the SA. Connection is not in
the SA: a tasker reads it from ATAK's marker for the platform, which ATAK flags stale when the SA
stops (STALE), clears when it comes back (CONNECTED), and in time deletes (DISCONNECTED; also shown
after the plugin's "Disconnected after" setting). Carry `<__group name role>` so ATAK treats the
platform as a team member.

`<contact endpoint>` makes the platform a contact (type `a-f-*` only). Over the mesh it must be
the platform's own reachable `IP:PORT:tcp`, as ATAK's own SA is: ATAK's contact list rejects a
`*` host except in the server-only form `*:-1:stcp` (`NetConnectString.parseConnectString`).
That lets it be sent to directly. `__taskable` puts
it in the tasking pane and shows its pipeline state. The state comes from the platform's own SA,
so it is still right if a reply is lost.

## Platform rules

1. Act only if your uid is one of the `<to>` elements.
2. Reply RECEIVED as soon as the task is parsed.
3. De-duplicate on `id`. For a task already seen, send your latest reply again and do nothing else.
4. Reply REJECTED `stale` if now > `stale`, or `superseded` if `time` is earlier than that of a task
   you already acted on from the same tasker (a delayed start must not undo a newer stop).
5. Commands are idempotent: start when running (or stop when stopped) is COMPLETE ("already …").
6. Send exactly one terminal reply. Send SA when tasking becomes `executing`, and again when it
   becomes `ready` or `failed`, so taskers see the new state straight away.
7. Address replies to `from`. Through a server, add `<marti><dest uid="{from}"/></marti>`.

## Delivery

A platform that hasn't replied gets the task again every 5 s, up to 4 attempts, then its row shows
"No reply to start" (or stop); it may still have acted. A new task to a platform replaces the one being resent. Nothing acknowledges a reply, so
if a COMPLETE is lost the task stays at RECEIVED. The pipeline state in the platform's SA is the
backstop.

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

