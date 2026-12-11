# CoT Tasking

Start and stop the pipeline on one or more platforms over CoT, on mesh radios or through a TAK
Server, and see each platform acknowledge it. One schema for both: [docs/SCHEMA.md](docs/SCHEMA.md).

## Layout

| file | role |
|---|---|
| `CotTaskingPlugin` | entry point: creates the data registry and passes it to the services and the panes |
| `Data/TaskingDataRegistry`, `Data/Platform`, `Data/Spotrep` | shared data only: spot reports, and one `Platform` per uid with connection (CONNECTED / STALE / DISCONNECTED), pipeline (RUNNING / PAUSED / STOPPED), tasking (READY / EXECUTING / FAILED, from the platform) plus a UI-only `requested` flag; `put` adds or updates it |
| `Services/TaskingServiceRegistry` | starts and stops everything below |
| `Services/TaskSchema` (+ `Task`, `TaskReply`, `TaskState`) | the wire format |
| `Services/TaskTransport` | send with `dispatchToContacts`, receive with `addOnCotEventListener` |
| `Services/TaskTracker` | tasker side: resends to silent platforms; applies each reply's `tasking` (the platform's own state) and the UI-only "requested" flag |
| `Services/SpotrepListener` | spot reports: markers whose `<link>` parent is a platform (ITEM_ADDED / REFRESH / REMOVED) and their imagery (ATAK's ATTACHMENT_RECEIVED after a data package import) |
| `Services/TaskableDetailHandler` | `<__taskable pipeline tasking>` in SA → puts the platform in the data registry (CotDetailHandler pattern); connection from ATAK's ITEM_STALE / ITEM_REFRESHED broadcasts (team members) and ITEM_REMOVED |
| `Panes/TaskingPaneRegistry`, `Panes/TaskingPane`, `Panes/SpotrepsTab` | UI with two tabs, Platforms and Spotreps: `getTaskingPane()` makes the pane on first use; listens to the services (`setPlatformListener`) and redraws on the main thread (`mv.post`) |
| `tools/platform_agent.py` | reference platform for non-ATAK systems (mesh or server), also a test tasker |

## How it works

It follows ATAK's own GeoChat:
- **Receive:** `addOnCotEventListener`. `CotMapAdapter` doesn't make map items from `t-` / `y-`
  types, so they go to listeners.
- **Send:** by contact, with `dispatchToContacts`. Commo routes each copy:
  - **Auto:** direct mesh unicast (TCP to the contact's SA endpoint) if the contact was heard
    directly in the last 60 s, otherwise the TAK Server with `<marti><dest>`.
  - **Mesh:** forces point to point. **TAK Server:** forces the server.

Multicast carries only SA (PLI and the `__taskable` advert). Over a relaying mesh (e.g. TrellisWare
TSM) the radios carry the unicast across hops; ATAK does no relaying itself.

## Using it

- **Operator:** toolbar → CoT Tasking → tick platforms (or All) → commsRoute → Start / Stop. Each platform
  row has three traffic lights (green / yellow / red): connection CONNECTED / STALE /
  DISCONNECTED, pipeline RUNNING / PAUSED / STOPPED, tasking READY / EXECUTING / FAILED from the
  platform's SA (with the reason under the row), or a local blue REQUESTED until it replies. The pane updates by itself.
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
   stop it. Through a server, TLS and groups limit who can. Add a tasker allow-list on platforms
   (and/or ATAK mesh encryption) before field use.
3. **Only RECEIVED is guaranteed.** If a COMPLETE is lost, the task stays at RECEIVED. The pipeline
   state in the platform's SA shows what actually happened.
4. **De-dup lives in RAM for 10 min.** Start/stop are idempotent, so a repeat after a platform restart is
   harmless. But a delayed old `start` arriving after a newer `stop` would still be acted on
   (within its 60 s stale window).
5. **Clocks** must agree within the TTL (60 s), or tasks are rejected as stale.
6. **Platforms must be contacts.** One that isn't shows UNREACHABLE (there is no broadcast fallback).
