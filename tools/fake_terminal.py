#!/usr/bin/env python3
"""Fake ZKTeco terminal over TCP, for the app's tests and the emulator. Standard library only.

Serves one connection at a time until killed. Every reply carries session 4242, the request's
reply ID and a ZK checksum. Made-up data only: the people and punches come from --csv.
"""
import argparse
import csv
import os
import socket
import struct
from datetime import datetime

SESSION = 4242
USERS_CAP, RECORDS_CAP = 1000, 100000
OK, ERR, UNAUTH, PREPARE, DATA = 2000, 2001, 2005, 1500, 1501
TIME_FMT = "%Y-%m-%d %H:%M:%S"


def checksum(p):
    """ZK checksum: 16-bit LE words summed with carry by subtracting 65535, then complemented."""
    s = 0
    for i in range(0, len(p) - 1, 2):
        s += p[i] | p[i + 1] << 8
        if s > 65535:
            s -= 65535
    if len(p) % 2:
        s += p[-1]
    while s > 65535:
        s -= 65535
    return (-s - 1) % 65535


def frame(cmd, reply_id, data=b""):
    """One TCP frame: 50 50 82 7d, LE length, then command, checksum, session, reply ID, data."""
    body = struct.pack("<4H", cmd, 0, SESSION, reply_id) + data
    body = body[:2] + struct.pack("<H", checksum(body)) + body[4:]
    return struct.pack("<HHI", 0x5050, 0x7D82, len(body)) + body


def encode_time(t):
    return ((t.year % 100) * 12 * 31 + (t.month - 1) * 31 + t.day - 1) * 86400 + (t.hour * 60 + t.minute) * 60 + t.second


def comm_key(key, session, ticks=50):
    """The 4-byte token a client sends in 1102 for this comm key and session."""
    k = (int(f"{key & 0xFFFFFFFF:032b}"[::-1], 2) + session) & 0xFFFFFFFF
    k0, k1, k2, k3 = (b ^ x for b, x in zip(struct.pack("<I", k), b"ZKSO"))
    t = ticks & 0xFF
    return bytes([k2 ^ t, k3 ^ t, t, k1 ^ t])


def users_blob(db):
    body = b"".join(struct.pack("<HB8s24sIx7sx24s", uid, 0, b"", name.encode(), 0, b"", user_id.encode())
                    for uid, (user_id, name) in enumerate(db["users"].items(), 1))
    return struct.pack("<I", len(body)) + body


def records_blob(db):
    uids = {user_id: uid for uid, user_id in enumerate(db["users"], 1)}
    body = b"".join(struct.pack("<H24sB4sB8x", uids.get(user_id, 0), user_id.encode(), verify,
                                struct.pack("<I", encode_time(t)), state)
                    for user_id, t, state, verify in db["records"])
    return struct.pack("<I", len(body)) + body


def seed(path):
    """The terminal's storage: users {user_id: name} and records [(user_id, time, state, verify)]."""
    db = {"users": {}, "records": []}
    with open(path, newline="", encoding="utf-8-sig") as f:
        for r in csv.DictReader(f):
            db["users"][r["user_id"]] = r["name"]
            db["records"].append((r["user_id"], datetime.strptime(r["timestamp"], TIME_FMT),
                                  int(r["punch_code"]), int(r["verify_code"])))
    return db


def store_att_log(db, data):
    """Parse a 3001 ATT_LOG payload and append the record."""
    fields = dict(kv.split("=", 1) for kv in data.rstrip(b"\0").decode().replace("\r\n", "\t").split("\t"))
    if fields["TableName"] != "ATT_LOG":
        raise ValueError(fields["TableName"])
    db["records"].append((fields["User_PIN"], datetime.strptime(fields["Verify_Time"], "%Y-%m-%dT%H:%M:%S"),
                          int(fields["Status"]), int(fields["Verify_Type"])))


def reply(a, db, st, cmd, data):
    """The command table. Returns (frames, close): frames is [(command, payload)], or None to send nothing."""
    ok, err, unauth = [(OK, b"")], [(ERR, b"")], [(UNAUTH, b"")]
    if cmd == 1001:
        return ok, True
    if cmd == 1000:
        return (unauth if a.commkey else ok), False
    if cmd == 1102:
        good = data == comm_key(a.commkey, SESSION)
        st["authed"] = st["authed"] or good
        return (ok if good else unauth), False
    if not st["authed"]:
        return unauth, False
    if cmd == 201:
        return [(OK, struct.pack("<I", encode_time(a.now or datetime.now())))], False
    if cmd == 50:
        users, records = len(db["users"]), len(db["records"])
        sizes = [0] * 20
        sizes[4], sizes[8], sizes[15], sizes[16] = users, records, USERS_CAP, RECORDS_CAP
        sizes[18], sizes[19] = USERS_CAP - users, RECORDS_CAP - records
        return [(OK, struct.pack("<20i", *sizes))], False
    if cmd == 1503:
        _, what, _, _ = struct.unpack("<bhii", data)
        if what not in (9, 13):
            return err, False
        st["blob"] = users_blob(db) if what == 9 else records_blob(db)
        if len(st["blob"]) <= a.max_direct:
            return [(DATA, st["blob"])], False
        return [(OK, b"\0" + struct.pack("<I", len(st["blob"])))], False
    if cmd == 1504:
        start, size = struct.unpack("<ii", data)
        chunk = st["blob"][start:start + size]
        if a.stream_chunks:
            n = a.split_data if a.split_data > 0 else max(len(chunk), 1)  # one 1501, or frames of at most N bytes
            pieces = [chunk[i:i + n] for i in range(0, len(chunk), n)] or [chunk]
            return [(PREPARE, struct.pack("<II", len(chunk), 0))] + [(DATA, piece) for piece in pieces] + [(OK, b"")], False
        return [(DATA, chunk)], False
    if cmd in (1502, 1013):
        return ok, False
    if cmd == 3001:
        if a.refuse_writes:
            return err, False
        store_att_log(db, data)
        return (None, True) if a.drop_after_write else (ok, False)
    if cmd in (66, 1017):
        return (err if a.refuse_feedback else ok), False
    return err, False


def read_exact(conn, n):
    buf = b""
    while len(buf) < n:
        chunk = conn.recv(n - len(buf))
        if not chunk:
            return None
        buf += chunk
    return buf


def serve(conn, a, db, log):
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    st = {"authed": not a.commkey, "blob": b""}
    while True:
        top = read_exact(conn, 8)
        if top is None or top[:4] != b"\x50\x50\x82\x7d":
            return
        body = read_exact(conn, struct.unpack("<I", top[4:])[0])
        if body is None:
            return
        cmd, _checksum, session, reply_id = struct.unpack("<4H", body[:8])
        log.write(f"{cmd} {session} {reply_id} {body[8:].hex()}\n")
        log.flush()
        try:
            frames, close = reply(a, db, st, cmd, body[8:])
        except (struct.error, KeyError, ValueError):  # malformed payload
            frames, close = [(ERR, b"")], False
        for command, payload in frames or []:  # one write per frame: zkteco-js parses one frame per data event
            conn.sendall(frame(command, reply_id, payload))
        if close:
            return


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--csv", required=True)
    p.add_argument("--host", default="127.0.0.1")
    p.add_argument("--port", type=int, default=4370)
    p.add_argument("--commkey", type=int, default=0)
    p.add_argument("--now", type=lambda s: datetime.strptime(s, TIME_FMT), help="fixed terminal clock, YYYY-MM-DD HH:MM:SS")
    p.add_argument("--refuse-writes", action="store_true")
    p.add_argument("--refuse-feedback", action="store_true")
    p.add_argument("--drop-after-write", action="store_true")
    p.add_argument("--max-direct", type=int, default=1024)
    p.add_argument("--stream-chunks", action="store_true")
    p.add_argument("--split-data", type=int, default=0, metavar="N",
                   help="with --stream-chunks, send each slice as 1501 frames of at most N bytes, back to back. "
                        "Clients that read one frame per socket read, such as zkteco-js and pyzk-plus, can stall "
                        "in this mode; it exists to test readers that parse by length")
    p.add_argument("--log")
    a = p.parse_args()
    db = seed(a.csv)
    with socket.create_server((a.host, a.port)) as srv, open(a.log or os.devnull, "w") as log:
        print(f"listening {a.host}:{srv.getsockname()[1]}", flush=True)
        while True:
            conn, _ = srv.accept()
            with conn:
                try:
                    serve(conn, a, db, log)
                except (OSError, struct.error):
                    pass


if __name__ == "__main__":
    main()
