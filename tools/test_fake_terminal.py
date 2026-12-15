"""Checks tools/fake_terminal.py from the outside with pyzk-plus (a black-box client only).

Run: .venv/bin/python -I tools/test_fake_terminal.py
"""
import csv
import importlib.util
import struct
import subprocess
import sys
import tempfile
from contextlib import contextmanager
from datetime import datetime
from pathlib import Path

from zk import ZK
from zk.exception import ZKErrorResponse

ROOT = Path(__file__).resolve().parent.parent
FAKE = ROOT / "tools" / "fake_terminal.py"
CSV = ROOT / "core" / "src" / "test" / "resources" / "sample.csv"
NOW = "2026-12-02 18:03:12"
FMT = "%Y-%m-%d %H:%M:%S"

with open(CSV, newline="", encoding="utf-8") as f:
    ROWS = list(csv.DictReader(f))
USERS = {r["user_id"]: r["name"] or "NN-" + r["user_id"] for r in ROWS}
PUNCHES = [(r["user_id"], datetime.strptime(r["timestamp"], FMT), int(r["punch_code"]), int(r["verify_code"])) for r in ROWS]


@contextmanager
def fake(*flags):
    """Start the fake on a free port; yield (port, log path); always kill it."""
    with tempfile.TemporaryDirectory() as tmp:
        log = Path(tmp) / "fake.log"
        cmd = [sys.executable, "-I", str(FAKE), "--csv", str(CSV), "--port", "0", "--now", NOW, "--log", str(log), *flags]
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, text=True)
        try:
            line = proc.stdout.readline()
            assert line.startswith("listening 127.0.0.1:"), "fake did not start: %r" % line
            yield int(line.strip().rsplit(":", 1)[1]), log
        finally:
            proc.kill()
            proc.wait()


def connect(port, password=0):
    return ZK("127.0.0.1", port, timeout=5, password=password, ommit_ping=True).connect()


@contextmanager
def session(port, password=0):
    conn = connect(port, password)
    try:
        yield conn
    finally:
        conn.disconnect()


def punches(conn):
    return [(a.user_id, a.timestamp, a.punch, a.status) for a in conn.get_attendance()]


def commands(log):
    return [int(line.split()[0]) for line in log.read_text().splitlines()]


def check_reads(*flags):
    with fake(*flags) as (port, log):
        with session(port) as conn:
            assert {u.user_id: u.name for u in conn.get_users()} == USERS, flags
            assert punches(conn) == PUNCHES, flags
            assert conn.get_time() == datetime.strptime(NOW, FMT), flags
        assert ("--max-direct" not in flags) or 1504 in commands(log), flags  # the chunked path ran


# 1-3: users, attendance and time; 4: the same through chunked and streamed reads
check_reads()
check_reads("--max-direct", "0")
check_reads("--max-direct", "0", "--stream-chunks")

# 5: comm key
with fake("--commkey", "123456") as (port, _):
    with session(port, 123456) as conn:
        assert conn.get_time() == datetime.strptime(NOW, FMT)
    try:
        connect(port, 0)
        raise AssertionError("password=0 must not connect")
    except ZKErrorResponse:
        pass

# 6: write accepted and stored, then refused and not stored
new = ("1", datetime(2026, 12, 2, 18, 3, 12), 1, 1)
other = ("2", datetime(2026, 12, 2, 18, 0, 5), 0, 15)  # state and verify type differ, so a swap would show
assert new not in PUNCHES and other not in PUNCHES
with fake() as (port, log):
    with session(port) as conn:
        assert conn.set_attendance("1", new[1], punch=1, status=1) is True
        assert conn.set_attendance("2", other[1], punch=0, status=15) is True
        assert punches(conn)[-2:] == [new, other] and len(punches(conn)) == len(PUNCHES) + 2
    # 7: the log of this session starts with 1000 and ends with 1001
    seen = commands(log)
    assert seen[0] == 1000 and seen[-1] == 1001, seen
with fake("--refuse-writes") as (port, _), session(port) as conn:
    try:
        conn.set_attendance("1", new[1], punch=1, status=1)
        raise AssertionError("write must be refused")
    except ZKErrorResponse:
        pass
    assert punches(conn) == PUNCHES

# reply checksum: known answer from a real write request (session 4242, reply ID 65535, checksum 23650)
spec = importlib.util.spec_from_file_location("fake_terminal", FAKE)
fake_terminal = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fake_terminal)
att_log = b"TableName=ATT_LOG\r\nUser_PIN=10\tVerify_Type=1\tVerify_Time=2026-12-02T18:03:12\tStatus=1\tWork_Code_ID=0\x00"
assert struct.unpack("<H", fake_terminal.frame(3001, 65535, att_log)[10:12])[0] == 23650

print("fake ok")
