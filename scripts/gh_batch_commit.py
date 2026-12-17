#!/usr/bin/env python3
"""用 GitHub Git Data API 一次性提交多个文件，绕开 GnuTLS 握手失败。

git push 在本机经常报 "GnuTLS recv error (-110)"；逐个文件走 Contents API 又会
产生多个 commit，每个都触发一次 CI（中间态还会编译失败）。这里改成构造一个
tree 一次性提交，只产生一个 commit、一次构建。

用法: gh_batch_commit.py <repo> <branch> <commit_msg> <file1> <file2> ...
"""
import base64, json, os, re, sys, time, urllib.error, urllib.request

REPO, BRANCH, MESSAGE = sys.argv[1], sys.argv[2], sys.argv[3]
FILES = sys.argv[4:]

with open(os.path.expanduser("~/.git-credentials")) as fh:
    match = re.search(r"gh[opu]_[A-Za-z0-9]{36}", fh.read())
if not match:
    sys.exit("no token in ~/.git-credentials")
TOKEN = match.group(0)
API = f"https://api.github.com/repos/{REPO}"


def call(method, path, payload=None):
    url = path if path.startswith("http") else f"{API}{path}"
    data = json.dumps(payload).encode() if payload is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {TOKEN}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data:
        req.add_header("Content-Type", "application/json")
    # 本机到 GitHub 的链路很慢（50KB blob 曾卡满 180s 超时），单次失败重试 4 轮，
    # 退避 5/10/20/40 秒。HTTPError 是确定性失败，直接返回不重试。
    last = None
    for attempt in range(5):
        try:
            with urllib.request.urlopen(req, timeout=600) as resp:
                body = resp.read().decode()
                return resp.status, json.loads(body) if body.strip() else {}
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read().decode() or "{}")
        except Exception as exc:  # 超时、连接重置、TLS 中断都走这里
            last = exc
            if attempt < 4:
                wait = 5 * (2 ** attempt)
                print(f"  retry {method} {path} after {type(exc).__name__} ({wait}s)", flush=True)
                time.sleep(wait)
    raise RuntimeError(f"{method} {path} failed after retries: {last}")


status, ref = call("GET", f"/git/ref/heads/{BRANCH}")
if status != 200:
    sys.exit(f"get ref failed {status}: {ref}")
head_sha = ref["object"]["sha"]

status, head_commit = call("GET", f"/git/commits/{head_sha}")
if status != 200:
    sys.exit(f"get commit failed {status}: {head_commit}")
base_tree = head_commit["tree"]["sha"]
print(f"head={head_sha[:8]} base_tree={base_tree[:8]}")

entries = []
for path in FILES:
    with open(path, "rb") as fh:
        raw = fh.read()
    status, blob = call("POST", "/git/blobs",
                        {"content": base64.b64encode(raw).decode(), "encoding": "base64"})
    if status not in (200, 201):
        sys.exit(f"blob failed for {path} {status}: {blob}")
    entries.append({"path": path, "mode": "100644", "type": "blob", "sha": blob["sha"]})
    print(f"blob {path} -> {blob['sha'][:8]} ({len(raw)}B)")

status, tree = call("POST", "/git/trees", {"base_tree": base_tree, "tree": entries})
if status not in (200, 201):
    sys.exit(f"tree failed {status}: {tree}")

status, commit = call("POST", "/git/commits",
                      {"message": MESSAGE, "tree": tree["sha"], "parents": [head_sha]})
if status not in (200, 201):
    sys.exit(f"commit failed {status}: {commit}")

status, updated = call("PATCH", f"/git/refs/heads/{BRANCH}",
                       {"sha": commit["sha"], "force": False})
if status != 200:
    sys.exit(f"ref update failed {status}: {updated}")

print(f"OK {commit['sha'][:8]} on {BRANCH} ({len(FILES)} files)")
