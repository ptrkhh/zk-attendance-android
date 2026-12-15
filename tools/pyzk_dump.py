#!/usr/bin/env python3
"""pyzk-plus side of the cross-check: prints what zkdump prints, using only get_users() and get_attendance().

Usage: .venv/bin/python -I tools/pyzk_dump.py HOST [PORT] [COMMKEY]
Read-only. On a real terminal the output is personal data: run it only through tools/crosscheck.sh.
"""
import sys

from zk import ZK


def numeric_first(user_id):
    """Sort key shared with ZkDump.kt: numeric IDs by value, then the rest as text."""
    try:
        return (int(user_id), user_id)
    except ValueError:
        return (sys.maxsize, user_id)


def main():
    host = sys.argv[1]
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 4370
    key = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    conn = ZK(host, port=port, timeout=10, password=key, ommit_ping=True).connect()
    try:
        users = {str(u.user_id): u.name for u in conn.get_users()}
        punches = [f"punch,{a.user_id},{a.timestamp:%Y-%m-%d %H:%M:%S}" for a in conn.get_attendance()]
    finally:
        conn.disconnect()
    out = open(sys.stdout.fileno(), "w", encoding="utf-8", newline="\n", closefd=False)  # not the locale's charset
    for user_id in sorted(users, key=numeric_first):
        print(f"user,{user_id},{users[user_id]}", file=out)
    for line in sorted(punches):
        print(line, file=out)
    out.flush()


if __name__ == "__main__":
    main()
