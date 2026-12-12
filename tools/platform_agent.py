#!/usr/bin/env python3
"""
Reference platform for the CoT Tasking plugin (start/stop), for platforms that do not run ATAK.
Implements the platform side of docs/SCHEMA.md (the plugin is the tasker side), in either mode:

  mesh    SA on mesh multicast 239.2.3.1:6969 with <contact endpoint="IP:PORT:tcp"/> (as ATAK's
          own SA), so ATAK makes it a contact reachable by TCP on PORT. Tasks arrive as unicast
          TCP on PORT. Replies go by TCP to the tasker's SA endpoint (ATAK: :4242).
  server  One TCP/TLS stream to a TAK Server. SA says endpoint "*:-1:stcp"; replies carry
          <marti><dest uid="TASKER"/></marti> so the server routes them to the tasker only.

The <__task> XML is identical in both modes.

  ./platform_agent.py mesh   --uid DRONE-1
  ./platform_agent.py server --uid DRONE-1 --server tak.example:8089 --cert c.pem --key c.key --ca ca.pem
  # act as a tasker (testing), several platforms at once:
  ./platform_agent.py mesh --uid PC-1 --port 4244 --send start --to DRONE-1 --to DRONE-2

  # ATAK in an Android emulator (behind its NAT; multicast can't reach it):
  adb emu redir add udp:16969:6969 && adb emu redir add tcp:14242:4242
  ./platform_agent.py mesh --uid DRONE-1 --endpoint-host 10.0.2.2 \
      --sa-to 127.0.0.1:16969 --reply-via 127.0.0.1:14242

Standard library only. Replace Pipeline with the real start/stop.
"""
import argparse
import datetime as dt
import logging
import socket
import ssl
import struct
import threading
import time
import uuid
import xml.etree.ElementTree as ET
from xml.sax.saxutils import quoteattr

MCAST_GRP, MCAST_PORT = "239.2.3.1", 6969
TASK_TYPE, DETAIL = "t-x-tsk", "__task"
STATE_TYPES = {"RECEIVED": "y-a-r", "COMPLETE": "y-c-s", "REJECTED": "y-c-f-r", "FAILED": "y-c-f"}
TYPE_STATES = {v: k for k, v in STATE_TYPES.items()}
TERMINAL = {"COMPLETE", "REJECTED", "FAILED"}
REMEMBER_S = 600
log = logging.getLogger("platform")


class Pipeline:
    """Stand-in. Replace start/stop with the real thing (subprocess, systemctl, an API...)."""
    def __init__(self):
        self.running = False

    def start(self):
        self.running = True

    def stop(self):
        self.running = False


# ── CoT ──────────────────────────────────────────────────────────────────────

def cot_time(t):
    return dt.datetime.fromtimestamp(t, dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


def parse_time(s):
    s = s.rstrip("Z")
    fmt = "%Y-%m-%dT%H:%M:%S.%f" if "." in s else "%Y-%m-%dT%H:%M:%S"
    return dt.datetime.strptime(s[:26], fmt).replace(tzinfo=dt.timezone.utc).timestamp()


def event_xml(uid, type_, detail, lat=0.0, lon=0.0, stale_s=60, how="h-e"):
    now = time.time()
    return (f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            f'<event version="2.0" uid={quoteattr(uid)} type="{type_}" how="{how}" '
            f'time="{cot_time(now)}" start="{cot_time(now)}" stale="{cot_time(now + stale_s)}">'
            f'<point lat="{lat}" lon="{lon}" hae="9999999.0" ce="9999999.0" le="9999999.0"/>'
            f'<detail>{detail}</detail></event>').encode()


def marti(*uids):
    return "<marti>" + "".join(f"<dest uid={quoteattr(u)}/>" for u in uids) + "</marti>"


def task_xml(command, targets, from_uid, callsign, via_server, ttl=60):
    tid = str(uuid.uuid4())
    tos = "".join(f"<to uid={quoteattr(u)}/>" for u in targets)
    d = (f'<{DETAIL} id="{tid}" command="{command}" from={quoteattr(from_uid)} '
         f'callsign={quoteattr(callsign)}>{tos}</{DETAIL}>')
    if via_server:
        d += marti(*targets)
    return tid, event_xml(tid, TASK_TYPE, d, stale_s=ttl)


def reply_xml(task, me, state, reason, tasking, via_server):
    d = (f'<{DETAIL} id={quoteattr(task["id"])} to={quoteattr(task["from"])} from={quoteattr(me)} '
         f'state="{state}" reason={quoteattr(reason)} tasking="{tasking}"/>')
    if via_server:
        d += marti(task["from"])
    return event_xml(f'{task["id"]}.{me}.{state.lower()}', STATE_TYPES[state], d)


def parse_event(raw):
    """('task', dict) | ('reply', dict) | ('sa', dict) | None"""
    if raw[:1] == b"\xbf":
        return None     # TAK protocol (protobuf); this agent speaks XML
    try:
        ev = ET.fromstring(raw)
    except ET.ParseError:
        return None
    detail = ev.find("detail")
    if ev.tag != "event" or detail is None:
        return None
    type_, td = ev.get("type", ""), detail.find(DETAIL)
    if type_ == TASK_TYPE and td is not None:
        t = dict(td.attrib)
        t["to"] = [e.get("uid") for e in td.findall("to") if e.get("uid")]
        t["time"], t["stale"] = parse_time(ev.get("time")), parse_time(ev.get("stale"))
        if t.get("id") and t.get("from") and t.get("command") in ("start", "stop") and t["to"]:
            return "task", t
        return None
    if type_ in TYPE_STATES and td is not None:
        return "reply", dict(td.attrib)
    contact = detail.find("contact")
    if contact is not None and contact.get("endpoint"):
        return "sa", {"uid": ev.get("uid"), "endpoint": contact.get("endpoint")}
    return None


def split_stream(buf):
    """Whole <event>...</event> documents off a TCP byte stream."""
    out = []
    while True:
        end = buf.find(b"</event>")
        if end < 0:
            return out, buf
        start = buf.find(b"<event")
        decl = buf.rfind(b"<?xml", 0, start) if start >= 0 else -1
        start = decl if 0 <= decl < start else start
        out.append(buf[max(start, 0):end + 8])
        buf = buf[end + 8:]


# ── Transports ───────────────────────────────────────────────────────────────

def local_ip():
    """This host's address on the default route (no packet is sent)."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]


class Mesh:
    via_server = False

    def __init__(self, port, iface="0.0.0.0", sa_to=(), endpoint_host=None, reply_via=None):
        self.port, self.iface = port, iface
        # Send every reply here instead of the tasker's own endpoint (e.g. an adb forward).
        self.reply_via = tuple(reply_via.rsplit(":", 1)) if reply_via else None
        if self.reply_via:
            self.reply_via = (self.reply_via[0], int(self.reply_via[1]))
        # ATAK's contact list needs a real host (it rejects "*:PORT:srctcp"), as ATAK's own
        # SA does ("ip:4242:tcp"): the address taskers can reach this platform on.
        self.endpoint_host = endpoint_host or (iface if iface != "0.0.0.0" else local_ip())
        self.sa_to = [(h, int(p)) for h, p in (x.rsplit(":", 1) for x in sa_to)]
        self.endpoints = {}     # uid -> (host, port), from SA
        self.tx = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
        self.tx.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 64)
        if iface != "0.0.0.0":
            self.tx.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(iface))

    def sa_endpoint(self):
        return f"{self.endpoint_host}:{self.port}:tcp"

    def run(self, on_event):
        threading.Thread(target=self._mcast_rx, args=(on_event,), daemon=True).start()
        srv = socket.socket()
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind(("0.0.0.0", self.port))
        srv.listen(16)
        log.info("mesh: tasks on TCP :%d, SA on %s:%d", self.port, MCAST_GRP, MCAST_PORT)
        while True:
            conn, peer = srv.accept()
            threading.Thread(target=self._tcp_rx, args=(conn, peer, on_event), daemon=True).start()

    def _tcp_rx(self, conn, peer, on_event):
        buf = b""
        with conn:
            conn.settimeout(30)
            try:
                while chunk := conn.recv(65536):
                    docs, buf = split_stream(buf + chunk)
                    for d in docs:
                        on_event(d, peer[0])
            except OSError:
                pass

    def _mcast_rx(self, on_event):
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind(("", MCAST_PORT))
        s.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP,
                     struct.pack("4s4s", socket.inet_aton(MCAST_GRP), socket.inet_aton(self.iface)))
        while True:
            data, peer = s.recvfrom(65536)
            on_event(data, peer[0])

    def learn(self, uid, endpoint, src_ip):
        host, port, proto = (endpoint.split(":") + ["", "", ""])[:3]
        if proto in ("tcp", "srctcp") and port.isdigit() and int(port) > 0:
            self.endpoints[uid] = (src_ip if host in ("*", "") or proto == "srctcp" else host, int(port))

    def send_sa(self, xml):
        self.tx.sendto(xml, (MCAST_GRP, MCAST_PORT))
        for dest in self.sa_to:        # e.g. into an Android emulator, which multicast can't reach
            self.tx.sendto(xml, dest)

    def send_to(self, uids, xml, src_ip=None):
        """Unicast TCP to each uid (as Commo does for a contact)."""
        for uid in uids:
            ep = self.reply_via or self.endpoints.get(uid) or ((src_ip, 4242) if src_ip else None)
            if not ep:
                log.warning("no endpoint for %s yet (no SA seen); not sent", uid)
                continue
            try:
                with socket.create_connection(ep, timeout=3) as c:
                    c.sendall(xml)
            except OSError as e:
                log.warning("TCP to %s %s failed: %s", uid, ep, e)


class Server:
    via_server = True
    on_connect = None

    def __init__(self, hostport, cert=None, key=None, ca=None, insecure=False):
        host, port = hostport.rsplit(":", 1)
        self.addr, self.ctx, self.sock = (host, int(port)), None, None
        self.lock = threading.Lock()
        if cert:
            self.ctx = ssl.create_default_context(cafile=ca) if ca else ssl.create_default_context()
            self.ctx.load_cert_chain(cert, key)
            if insecure:
                self.ctx.check_hostname, self.ctx.verify_mode = False, ssl.CERT_NONE

    def sa_endpoint(self):
        return "*:-1:stcp"

    def run(self, on_event):
        while True:
            try:
                raw = socket.create_connection(self.addr, timeout=10)
                s = self.ctx.wrap_socket(raw, server_hostname=self.addr[0]) if self.ctx else raw
                s.settimeout(None)
                with self.lock:
                    self.sock = s
                log.info("server: connected to %s:%d%s", *self.addr, " (TLS)" if self.ctx else "")
                if self.on_connect:
                    self.on_connect()
                buf = b""
                while chunk := s.recv(65536):
                    docs, buf = split_stream(buf + chunk)
                    for d in docs:
                        on_event(d, None)
                raise OSError("server closed the stream")
            except OSError as e:
                log.warning("server: %s; reconnecting in 5 s", e)
                with self.lock:
                    self.sock = None
                time.sleep(5)

    def learn(self, *_):
        pass

    def _send(self, xml):
        with self.lock:
            if self.sock is None:
                return log.warning("server: not connected; dropped")
            try:
                self.sock.sendall(xml)
            except OSError as e:
                log.warning("server: send failed (%s)", e)

    send_sa = _send

    def send_to(self, uids, xml, src_ip=None):
        self._send(xml)      # routing is the <marti> already in the XML


# ── Platform behaviour ─────────────────────────

class Agent:
    def __init__(self, uid, callsign, net, lat, lon, cot_type, pipeline):
        self.uid, self.callsign, self.net = uid, callsign, net
        self.lat, self.lon, self.cot_type, self.pipeline = lat, lon, cot_type, pipeline
        self.seen, self.lock = {}, threading.Lock()    # task id -> (time, last reply xml or None)
        self.acting = threading.Lock()                 # one task at a time
        self.newest = {}                               # tasker uid -> time of its newest task
        self.taskers = set()                           # uids allowed to task us; empty = anyone
        self.replies = []                              # for --send
        self.tasking, self.tasking_reason = "ready", ""  # advertised in SA: ready|executing|failed
        self.sa_stale, self.sa_for = 60, None          # SA stale window (s); stop SA after (s)

    def sa(self):
        d = f'<contact callsign={quoteattr(self.callsign)} endpoint="{self.net.sa_endpoint()}"/>'
        # A team member: ATAK then reports it stale / back (ITEM_STALE / ITEM_REFRESHED).
        d += '<__group name="Cyan" role="Team Member"/>'
        if self.pipeline:
            reason = f' reason={quoteattr(self.tasking_reason)}' if self.tasking_reason else ""
            d += (f'<__taskable pipeline="{"running" if self.pipeline.running else "stopped"}"'
                  f' tasking="{self.tasking}"{reason}/>')
        return event_xml(self.uid, self.cot_type, d, self.lat, self.lon,
                         stale_s=self.sa_stale, how="m-g")

    def sa_loop(self, every=5):
        until = time.time() + self.sa_for if self.sa_for else None
        while until is None or time.time() < until:
            self.net.send_sa(self.sa())
            time.sleep(every)
        log.info("SA stopped (--sa-for %ss): going silent, still answering tasks", self.sa_for)

    def on_event(self, raw, src_ip):
        parsed = parse_event(raw)
        if not parsed:
            return
        kind, body = parsed
        if kind == "sa":
            self.net.learn(body["uid"], body["endpoint"], src_ip)
        elif kind == "reply" and body.get("to") == self.uid:
            self.replies.append(body)
            log.info("reply %s from %s: %s %s tasking=%s", body["id"][:8], body.get("from"),
                     body.get("state"), body.get("reason", ""), body.get("tasking"))
        elif kind == "task" and self.pipeline and self.uid in body["to"]:
            self.on_task(body, src_ip)

    def reply(self, t, state, reason, src_ip):
        xml = reply_xml(t, self.uid, state, reason, self.tasking, self.net.via_server)
        with self.lock:
            self.seen[t["id"]] = (self.seen[t["id"]][0], xml)
        log.info("%s %s -> %s %s", t["command"], t["id"][:8], state, reason)
        self.net.send_to([t["from"]], xml, src_ip)

    def on_task(self, t, src_ip):
        with self.lock:
            now = time.time()
            for k in [k for k, (ts, _) in self.seen.items() if ts < now - REMEMBER_S]:
                del self.seen[k]
            dup = t["id"] in self.seen
            last = self.seen[t["id"]][1] if dup else None
            if not dup:
                self.seen[t["id"]] = (now, None)
        if dup:                                       # resend: repeat answer, never re-run
            if last:
                self.net.send_to([t["from"]], last, src_ip)
            return
        with self.acting:
            self.act(t, src_ip)

    def refusal(self, t):
        """Why not to act on t, or None."""
        if self.taskers and t["from"] not in self.taskers:
            return "not an allowed tasker"
        if time.time() > t["stale"]:
            return "stale"
        if t["time"] < self.newest.get(t["from"], 0):
            return "superseded"                       # a newer task from it got here first
        return None

    def act(self, t, src_ip):
        why = self.refusal(t)
        if why:
            return self.reply(t, "REJECTED", why, src_ip)
        self.newest[t["from"]] = t["time"]
        start = t["command"] == "start"
        self.tasking, self.tasking_reason = "executing", ""
        self.reply(t, "RECEIVED", "", src_ip)         # "picked up", tasking="executing"
        self.net.send_sa(self.sa())
        try:
            if self.pipeline.running == start:
                note = "already running" if start else "already stopped"
            else:
                self.pipeline.start() if start else self.pipeline.stop()
                note = "started" if start else "stopped"
            self.tasking = "ready"
            self.reply(t, "COMPLETE", note, src_ip)
        except Exception as e:     # noqa: BLE001 - any pipeline failure is reported
            self.tasking, self.tasking_reason = "failed", str(e)
            self.reply(t, "FAILED", str(e), src_ip)
        self.net.send_sa(self.sa())                   # advertise the new state now


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("mode", choices=["mesh", "server"])
    ap.add_argument("--uid", required=True)
    ap.add_argument("--callsign")
    ap.add_argument("--type", default="a-f-A-M-F-Q", help="CoT type of this platform's SA (default: UAV)")
    ap.add_argument("--lat", type=float, default=0.0)
    ap.add_argument("--lon", type=float, default=0.0)
    ap.add_argument("--port", type=int, default=4243, help="mesh: TCP port tasks arrive on")
    ap.add_argument("--iface", default="0.0.0.0", help="mesh: interface IP for multicast")
    ap.add_argument("--endpoint-host", help="mesh: address put in the SA endpoint, that taskers "
                    "connect to (default: --iface, else this host's IP). Emulator: 10.0.2.2")
    ap.add_argument("--reply-via", metavar="HOST:PORT", help="mesh: send all replies here instead "
                    "of the tasker's endpoint. Emulator: 127.0.0.1:14242 after "
                    "`adb emu redir add tcp:14242:4242` (adb forward does not reach ATAK)")
    ap.add_argument("--sa-stale", type=float, default=60,
                    help="SA stale window in s (ATAK marks it stale 1.5x this after the last SA)")
    ap.add_argument("--sa-for", type=float, help="stop sending SA after this many s (test stale / "
                    "disconnected); tasks are still answered")
    ap.add_argument("--sa-to", action="append", default=[], metavar="HOST:PORT",
                    help="mesh: also unicast SA here (repeatable), e.g. an emulator UDP redirect")
    ap.add_argument("--server", help="server: host:port of the TAK Server streaming input")
    ap.add_argument("--cert")
    ap.add_argument("--key")
    ap.add_argument("--ca")
    ap.add_argument("--insecure", action="store_true")
    ap.add_argument("--tasker", action="append", default=[], metavar="UID",
                    help="only this tasker may start/stop us (repeatable; default: anyone). Uids can be "
                    "forged on an unencrypted mesh")
    ap.add_argument("--send", choices=["start", "stop"], help="act as a tasker: send one task")
    ap.add_argument("--to", action="append", default=[], help="with --send: platform uid (repeatable)")
    ap.add_argument("-v", action="store_true")
    a = ap.parse_args()
    logging.basicConfig(level=logging.DEBUG if a.v else logging.INFO, format="%(asctime)s %(message)s")

    if a.mode == "server":
        if not a.server:
            ap.error("server mode needs --server host:port")
        net = Server(a.server, a.cert, a.key, a.ca, a.insecure)
    else:
        net = Mesh(a.port, a.iface, a.sa_to, a.endpoint_host, a.reply_via)
    agent = Agent(a.uid, a.callsign or a.uid, net, a.lat, a.lon, a.type,
                  None if a.send else Pipeline())
    agent.sa_stale, agent.sa_for, agent.taskers = a.sa_stale, a.sa_for, set(a.tasker)
    if isinstance(net, Server):
        net.on_connect = lambda: net.send_sa(agent.sa())
    threading.Thread(target=net.run, args=(agent.on_event,), daemon=True).start()
    threading.Thread(target=agent.sa_loop, args=(min(5, a.sa_stale / 2),), daemon=True).start()

    if not a.send:
        while True:
            time.sleep(3600)

    if not a.to:
        ap.error("--send needs at least one --to")
    time.sleep(6)       # let SAs arrive so endpoints are known
    tid, xml = task_xml(a.send, a.to, a.uid, agent.callsign, net.via_server)
    pending = set(a.to)
    for _ in range(4):                                # resend only to the silent ones
        net.send_to(sorted(pending), xml)
        time.sleep(5)
        pending -= {r["from"] for r in agent.replies if r["id"] == tid}
        if not pending:
            break
    time.sleep(2)
    for uid in a.to:
        print(uid, [r["state"] for r in agent.replies if r["id"] == tid and r["from"] == uid] or "no reply")


if __name__ == "__main__":
    main()
