# CoT Tasking

Start and stop the pipeline on one or more platforms, and change their presets, over CoT, on mesh radios or through a TAK
Server, and see each platform acknowledge it. One schema for both: [docs/SCHEMA.md](docs/SCHEMA.md).

## Layout

| file | role |
|---|---|
| `CotTaskingPlugin` | entry point: creates the data registry and passes it to the services and the panes |
| `Data/TaskingDataRegistry`, `Data/Platform` | one `Platform` per uid, from its SA and task replies |
| `Services/TaskingServiceRegistry` | starts and stops the services, hears when imagery arrives, and reads connection and spot reports from ATAK's own markers |
| `Services/TaskingCotProcessor` | `<Tasking>` in a platform's PLI → the data registry (battery comes from ATAK's marker); hears when ATAK marks a platform stale |
| `Services/TaskTracker` | sends start/stop/preset, resends to silent platforms (one task in hand per platform), applies replies |
| `Services/TaskSchema` | the wire format |
| `Panes/TaskingPaneRegistry` | opens the panes, one at a time, and redraws the open one when a platform, spotrep or task changes |
| `Panes/LandingPane`, `Panes/SpotrepsPane` | the platforms (main pane) and the spot reports |
| `Panes/PaneTabs` | the tabs at the top of both, to switch between them |
| `tools/platform_agent.py` | reference platform for non-ATAK systems (mesh or server), also a test tasker |

## How it works

It follows ATAK's own GeoChat:
- **Receive:** `addOnCotEventListener`. `CotMapAdapter` doesn't make map items from `t-` / `y-`
  types, so they go to listeners.
- **Send:** by contact, with `CotDispatcher.dispatch(event, {toUIDs}, method)`. Commo routes each copy:
  - **Auto:** direct mesh unicast (TCP to the contact's SA endpoint) if the contact was heard
    directly in the last 60 s, otherwise the TAK Server with `<marti><dest>`.
  - **Mesh:** forces point to point. **TAK Server:** forces the server.

Multicast carries only SA (the PLI, with its `<Tasking>`). Over a relaying mesh (e.g. TrellisWare
TSM) the radios carry the unicast across hops; ATAK does no relaying itself.

## Using it

- **Operator:** toolbar → CoT Tasking → tick platforms (tap the row, or Select all; only those
  with `PIPELINE_CONTROL` have a box) → Start / Stop, which show how many platforms they will
  task. Route picks mesh or TAK Server. Each row shows the callsign and battery, the active
  task and its status, the pipeline status pill, and the active preset: tap it, pick another and Apply
  (held while a task to that platform awaits its reply). A line under the task appears only when
  it matters: the link if stale or lost (the rest is then dimmed: it is only what we last heard),
  then our last task and its state (REQUESTED → [ACCEPTED → IN PROGRESS →] COMPLETED SUCCESS, or REJECTED / COMPLETED FAILED; FAILED after 3 tries with no reply). Red means something is wrong. The crosshair
  pans to the platform. The Spotreps tab lists reports newest first; tap one to pan to it and see
  its imagery.
- **Platform:** follow docs/SCHEMA.md, or start from `tools/platform_agent.py`
  and replace its `Pipeline` class.

```
tools/platform_agent.py mesh   --uid DRONE-1            # --slow 5: start/stop take 5 s: accepted, in_progress, completed
tools/platform_agent.py server --uid DRONE-1 --server tak.example:8089 --cert c.pem --key c.key --ca ca.pem
tools/platform_agent.py mesh   --uid PC-1 --port 4244 --send start --to DRONE-1 --to DRONE-2
tools/platform_agent.py mesh   --uid PC-1 --port 4244 --send preset --preset-uid wide --to DRONE-1
```

## Build

`./gradlew assembleCivDebug`. The template takes its version from git, so make one commit first.

## Limitations

1. **Not yet tested on devices or a real TAK Server.** The plugin compiles against the 5.7 SDK.
   The Python agent passed end-to-end tests over multicast + TCP, and through a fake server that
   routes by `marti` (several targets, a retry, and a bystander that is left alone).
2. **No authentication of the tasker.** Anyone who can reach a platform over the mesh can start or
   stop it. Through a server, TLS and groups limit who can. `platform_agent.py --tasker CALLSIGN` limits it
   by callsign, which can be forged, so use ATAK mesh encryption as well in the field.
3. **The final reply is trusted to arrive.** If it is lost, a long task stays at IN PROGRESS. The
   platform's PLI shows what actually happened.
4. **De-dup and ordering live in RAM.** Start/stop are idempotent, so a repeat after a platform
   restart is harmless, but just after one a delayed old `start` could be acted on (within 60 s).
5. **Clocks** must agree within the TTL (60 s), or tasks are rejected as stale.
6. **Platforms must be contacts.** One that isn't shows "Not a contact" (there is no broadcast fallback).
