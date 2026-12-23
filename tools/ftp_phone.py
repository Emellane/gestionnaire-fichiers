#!/usr/bin/env python3
"""Small FTPS client for a phone running DroidServer Pro or another FTPS server.

Configuration is read from environment variables:
    PHONE_FTP_HOST      server host or IP address (required)
    PHONE_FTP_PORT      explicit FTPS port (default: 2121)
    PHONE_FTP_USER      login name (required)
    PHONE_FTP_PASSWORD  login password (required)

Usage:
    python ftp_phone.py ls [path]
    python ftp_phone.py get <remote> <local>
    python ftp_phone.py put <local> <remote>
    python ftp_phone.py mkdir <path>
    python ftp_phone.py rm <path>
    python ftp_phone.py rmdir <path>
    python ftp_phone.py pwd
"""
from __future__ import annotations

import argparse
import ftplib
import os
import ssl
import sys
from pathlib import Path

DEFAULT_HOST = os.environ.get("PHONE_FTP_HOST", "")
DEFAULT_PORT = int(os.environ.get("PHONE_FTP_PORT", "2121"))
DEFAULT_USER = os.environ.get("PHONE_FTP_USER", "")
DEFAULT_PASSWORD = os.environ.get("PHONE_FTP_PASSWORD", "")


def connect() -> ftplib.FTP_TLS:
    if not DEFAULT_HOST or not DEFAULT_USER or not DEFAULT_PASSWORD:
        raise SystemExit(
            "Set PHONE_FTP_HOST, PHONE_FTP_USER and PHONE_FTP_PASSWORD before running this script."
        )
    context = ssl.create_default_context()
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    ftp = ftplib.FTP_TLS(context=context)
    ftp.connect(DEFAULT_HOST, DEFAULT_PORT, timeout=15)
    ftp.auth()
    ftp.login(DEFAULT_USER, DEFAULT_PASSWORD)
    ftp.prot_p()
    ftp.set_pasv(True)
    ftp.encoding = "utf-8"
    return ftp


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["ls", "get", "put", "mkdir", "rm", "rmdir", "pwd"])
    parser.add_argument("args", nargs="*")
    ns = parser.parse_args()
    ftp = connect()
    try:
        if ns.action == "pwd":
            print(ftp.pwd())
        elif ns.action == "ls":
            path = ns.args[0] if ns.args else "."
            lines: list[str] = []
            try:
                ftp.retrlines(f"LIST {path}", lines.append)
            except ftplib.error_perm:
                ftp.retrlines(f"MLSD {path}", lines.append)
            for line in lines:
                print(line)
        elif ns.action == "get":
            remote, local = ns.args[0], Path(ns.args[1])
            local.parent.mkdir(parents=True, exist_ok=True)
            with local.open("wb") as handle:
                ftp.retrbinary(f"RETR {remote}", handle.write)
            print(f"OK {local} ({local.stat().st_size} bytes)")
        elif ns.action == "put":
            local, remote = Path(ns.args[0]), ns.args[1]
            with local.open("rb") as handle:
                ftp.storbinary(f"STOR {remote}", handle, blocksize=64 * 1024)
            print(f"OK {remote} ({local.stat().st_size} bytes)")
        elif ns.action == "mkdir":
            print(ftp.mkd(ns.args[0]))
        elif ns.action == "rm":
            print(ftp.delete(ns.args[0]))
        elif ns.action == "rmdir":
            print(ftp.rmd(ns.args[0]))
    finally:
        try:
            ftp.quit()
        except Exception:
            ftp.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
