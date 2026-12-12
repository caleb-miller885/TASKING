# CoT Tasking

Start and stop the pipeline on one or more platforms over CoT, on mesh radios or through a TAK
Server, and see each platform acknowledge it. One schema for both: [docs/SCHEMA.md](docs/SCHEMA.md).

## Layout

| file | role |
|---|---|
| `CotTaskingPlugin` | entry point: creates the data registry and passes it to the services and the panes |
| `Data/TaskingDataRegistry`, `Data/Platform` | one `Platform` per uid, from its SA and task replies |
| `Services/TaskingServiceRegistry` | starts and stops the services, ticks once a second, and reads connection and spot reports from ATAK's own markers |
| `Services/TaskableDetailHandler` | `<__taskable>` in a platform's SA → the data registry |
| `Services/TaskTracker` | sends start/stop, resends to silent platforms (one task in hand per platform), applies replies |
| `Services/TaskSchema` | the wire format |
| `Panes/TaskingPaneRegistry`, `Panes/TaskingPane`, `Panes/SpotrepsTab` | the pane and its two tabs, redrawn every second while open |
| `tools/platform_agent.py` | reference platform for non-ATAK systems (mesh or server), also a test tasker |

## How it works

It follows ATAK's own GeoChat:
- **Receive:** `addOnCotEventListener`. `CotMapAdapter` doesn't make map items from `t-` / `y-`
  types, so they go to listeners.
- **Send:** by contact, with `CotDispatcher.dispatch(event, {toUIDs}, method)`. Commo routes each copy:
  - **Auto:** direct mesh unicast (TCP to the contact's SA endpoint) if the contact was heard
    directly in the last 60 s, otherwise the TAK Server with `<marti><dest>`.
  - **Mesh:** forces point to point. **TAK Server:** forces the server.

Multicast carries only SA (PLI and the `__taskable` advert). Over a relaying mesh (e.g. TrellisWare
TSM) the radios carry the unicast across hops; ATAK does no relaying itself.

## Using it

- **Operator:** toolbar → CoT Tasking → tick platforms (tap the row, or Select all) → Start / Stop,
  which show how many platforms they will task. Route picks mesh or TAK Server. Each row has the
  pipeline state, and one line saying what matters now: the link if it is stale or lost (the
  pipeline is then dimmed: it is only what we last heard), then the task. Red means something is
  wrong. The crosshair pans to the platform. The Spotreps tab lists reports newest first; tap one
  to pan to it and see its imagery.
- **Platform:** follow docs/SCHEMA.md, or start from `tools/platform_agent.py`
  and replace its `Pipeline` class.

```
tools/platform_agent.py mesh   --uid DRONE-1
tools/platform_agent.py server --uid DRONE-1 --server tak.example:8089 --cert c.pem --key c.key --ca ca.pem
tools/platform_agent.py mesh   --uid PC-1 --port 4244 --send start --to DRONE-1 --to DRONE-2
```

## Build

`./gradlew assembleCivDebug`. The template takes its version from git, so make one commit first.

## Limitations

1. **Not yet tested on devices or a real TAK Server.** The plugin compiles against the 5.7 SDK.
   The Python agent passed end-to-end tests over multicast + TCP, and through a fake server that
   routes by `marti` (several targets, a retry, and a bystander that is left alone).
2. **No authentication of the tasker.** Anyone who can reach a platform over the mesh can start or
   stop it. Through a server, TLS and groups limit who can. `platform_agent.py --tasker UID` limits it
   by uid, which can be forged, so use ATAK mesh encryption as well in the field.
3. **Only RECEIVED is guaranteed.** If a COMPLETE is lost, the task stays at RECEIVED. The pipeline
   state in the platform's SA shows what actually happened.
4. **De-dup and ordering live in RAM.** Start/stop are idempotent, so a repeat after a platform
   restart is harmless, but just after one a delayed old `start` could be acted on (within 60 s).
5. **Clocks** must agree within the TTL (60 s), or tasks are rejected as stale.
6. **Platforms must be contacts.** One that isn't shows "Not a contact" (there is no broadcast fallback).
