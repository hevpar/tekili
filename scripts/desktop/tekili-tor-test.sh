#!/usr/bin/env bash
# Têkilî desktop: Tor-only check without root.
#
# Starts the desktop app with a throw-away profile (own XDG_CONFIG_HOME/XDG_DATA_HOME, the real profile is not
# touched) under strace and records every connect() and execve() of the app and its child processes.
# Afterwards every connection is attributed to its program: only the embedded tor may connect to an address
# outside 127.0.0.0/8; any other connection outside loopback is reported as a leak.
#
# Usage: scripts/desktop/tekili-tor-test.sh [app-launcher] [seconds]
#   app-launcher  default: apps/multiplatform/release/main/app/tekili/bin/tekili (gradlew :desktop:createDistributable)
#   seconds       default: 300; use the time to create a test profile and an invitation link,
#                 then stop tor (pkill -f "<test dir>/data/tekili/tor/bin/tor") and try again.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="${1:-$root/apps/multiplatform/release/main/app/tekili/bin/tekili}"
secs="${2:-300}"
[ -x "$app" ] || { echo "launcher not found: $app"; exit 1; }
command -v strace >/dev/null || { echo "strace is missing"; exit 1; }

dir="$(mktemp -d "${TMPDIR:-/tmp}/tekili-tor-test.XXXXXX")"
mkdir -p "$dir/config" "$dir/data"
echo "test profile: $dir"
echo "embedded tor will run from: $dir/data/tekili/tor/bin/tor (a firewall may ask about it)"

set +e
XDG_CONFIG_HOME="$dir/config" XDG_DATA_HOME="$dir/data" \
  timeout --signal=TERM "$secs" strace -f -qq -e trace=connect,execve -s 200 -o "$dir/strace.log" "$app" >"$dir/app.log" 2>&1
set -e
pkill -f "$dir/data/tekili/tor/bin/tor" 2>/dev/null || true

python3 -I - "$dir/strace.log" <<'PY'
import re, sys
from collections import Counter
exe_of, conns, leaks = {}, Counter(), []
re_exec = re.compile(r'^(\d+)\s+execve\("([^"]+)"')
re_conn = re.compile(r'^(\d+)\s+connect\(\d+, \{sa_family=(AF_INET6?|AF_UNIX|AF_NETLINK)(.*)$')
re_port = re.compile(r'sin6?_port=htons\((\d+)\)')
re_a4 = re.compile(r'inet_addr\("([^"]+)"\)')
re_a6 = re.compile(r'inet_pton\(AF_INET6, "([^"]+)"')
re_ret = re.compile(r'\)\s*=\s*(-?\d+)(?:\s+(\w+))?')
for line in open(sys.argv[1], errors="replace"):
    me = re_exec.match(line)
    if me and "ENOENT" not in line:
        exe_of[me.group(1)] = me.group(2); continue
    mc = re_conn.match(line)
    if not mc or mc.group(2) in ("AF_UNIX", "AF_NETLINK"):
        continue
    rest = mc.group(3)
    addr = (re_a4.search(rest) or re_a6.search(rest))
    addr = addr.group(1) if addr else "?"
    port = re_port.search(rest); port = port.group(1) if port else ""
    r = re_ret.search(rest); res = "ok" if r and r.group(1) == "0" else (r.group(2) if r and r.group(2) else "?")
    name = exe_of.get(mc.group(1), "java").rsplit("/", 1)[-1]
    conns[(name, addr, port, res)] += 1
    if not (addr.startswith("127.") or addr in ("::1", "::ffff:127.0.0.1")) and name != "tor":
        leaks.append(line.strip())
for k, v in sorted(conns.items()):
    print(f"  {k[0]:<10} {k[1]:>40}:{k[2]:<5} {k[3]:<12} x{v}")
print("tor outside loopback:", sum(v for k, v in conns.items() if k[0] == "tor" and not k[1].startswith("127.")))
print("LEAKS:", len(leaks))
for l in leaks[:20]:
    print("  ", l[:240])
sys.exit(1 if leaks else 0)
PY
