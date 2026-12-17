#!/usr/bin/env python3
"""通过 GitHub Contents API 提交单个文件，绕开 GnuTLS 握手失败。

用法: gh_put.py <repo> <branch> <local_path> <remote_path> <commit_msg>
"""
import base64
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request

REPO = sys.argv[1]
BRANCH = sys.argv[2]
LOCAL = sys.argv[3]
REMOTE = sys.argv[4]
MESSAGE = sys.argv[5]

CRED = os.path.expanduser("~/.git-credentials")
with open(CRED) as fh:
    raw = fh.read()
match = re.search(r"gh[opu]_[A-Za-z0-9]{36}", raw)
if not match:
    sys.exit("no token found in ~/.git-credentials")
TOKEN = match.group(0)

API = f"https://api.github.com/repos/{REPO}/contents/{REMOTE}"


def call(method, url, payload=None):
    data = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {TOKEN}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            body = resp.read().decode()
            return resp.status, json.loads(body) if body.strip() else {}
    except urllib.error.HTTPError as exc:
        return exc.code, json.loads(exc.read().decode() or "{}")


status, current = call("GET", f"{API}?ref={BRANCH}")
sha = None
if status == 200:
    sha = current.get("sha")
elif status != 404:
    sys.exit(f"GET failed {status}: {current}")

with open(LOCAL, "rb") as fh:
    content = base64.b64encode(fh.read()).decode()

payload = {"message": MESSAGE, "content": content, "branch": BRANCH}
if sha:
    payload["sha"] = sha

status, result = call("PUT", API, payload)
if status not in (200, 201):
    sys.exit(f"PUT failed {status}: {result}")

commit = result.get("commit", {})
print(f"OK {REMOTE} -> {commit.get('sha', '?')[:8]} ({BRANCH})")
