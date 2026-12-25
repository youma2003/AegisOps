"""End-to-end check of the DDoS scenario on the Docker stack in prod mode (CI job "e2e", M1).

Expects: docker compose -f deploy/docker-compose.yml -f deploy/compose.prod.yml --profile apps up -d
Talks only to Nginx (http://localhost by default) and uses the apps' public REST APIs, like a user would:

  1. the 3 apps answer through Nginx and telemetry sees web-01
  2. a DDoS on web-01 makes it DEGRADED
  3. shield detects it with its default rules and names both attackers
  4. commander opens exactly one incident (2 replicas, one Kafka consumer group)
  5. blocking both attackers in shield brings web-01 back to normal traffic (the probe obeys aegis.firewall.commands)
  6. a killed telemetry replica does not stop the API (Nginx uses the other one; only the request in flight
     at the crash may fail)

Settings (environment): AEGIS_URL (default http://localhost), TELEMETRY_API_KEY (default local-demo-key),
AEGIS_ADMIN_USERNAME / AEGIS_ADMIN_PASSWORD (shield's admin, as in .env), COMPOSE_PROJECT (default aegisops).
Exit code 0 = every step passed; 1 = the first failed step, with what was seen.
"""

import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime

BASE = os.environ.get("AEGIS_URL", "http://localhost").rstrip("/")
API_KEY = os.environ.get("TELEMETRY_API_KEY", "local-demo-key")
PROJECT = os.environ.get("COMPOSE_PROJECT", "aegisops")
SERVER = "web-01"
SCENARIO = "DDoS on web-01"
T0 = time.monotonic()


class StepFailed(Exception):
    pass


def log(msg):
    print(f"[{time.monotonic() - T0:6.1f}s] {msg}", flush=True)


def call(method, path, body=None, headers=None, timeout=10):
    """Returns (status, parsed JSON or None). Network errors and 5xx come back as a status, never raise."""
    req = urllib.request.Request(BASE + path, method=method,
                                 data=None if body is None else json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            text = resp.read()
            return resp.status, json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        return e.code, None
    except (urllib.error.URLError, TimeoutError, ConnectionError):
        return 0, None


def wait_for(what, check, timeout_s, every_s=2):
    """Calls check() until it returns a truthy value; fails with the last value seen."""
    deadline, last = time.monotonic() + timeout_s, None
    while time.monotonic() < deadline:
        last = check()
        if last:
            return last
        time.sleep(every_s)
    raise StepFailed(f"{what}: not reached within {timeout_s}s (last seen: {last!r})")


TELEMETRY = {"X-API-Key": API_KEY}


def metrics():
    status, m = call("GET", f"/telemetry/api/v1/servers/{SERVER}/metrics", headers=TELEMETRY)
    return m if status == 200 else None


def step1_apps_up():
    def all_up():
        codes = {
            "telemetry": call("GET", "/telemetry/api/v1/servers", headers=TELEMETRY)[0],
            "shield": call("GET", "/shield/api/v1/rules")[0],          # 401 = up, and secured
            "commander": call("GET", "/commander/api/v1/incidents")[0],   # 401 = up, and secured (core-ws JWT)
        }
        return codes if codes == {"telemetry": 200, "shield": 401, "commander": 401} else False
    wait_for("telemetry 200, shield 401 and commander 401 (secured) through Nginx", all_up, 240, 3)
    wait_for(f"live metrics of {SERVER} (telemetry registered the fleet on the probe)", metrics, 90)
    log(f"✔ 1. the 3 apps answer through Nginx; {SERVER} sends metrics")


def step2_ddos():
    status, run = call("POST", "/telemetry/api/v1/chaos/runs", {"scenarioName": SCENARIO}, TELEMETRY)
    if status != 201:
        raise StepFailed(f"start '{SCENARIO}': HTTP {status}, want 201")
    m = wait_for(f"{SERVER} DEGRADED", lambda: (m := metrics()) and m["status"] == "DEGRADED" and m, 30)
    log(f"✔ 2. DDoS started (chaos {run['chaosId']}): {SERVER} DEGRADED, {m['requestsPerSec']} req/s")
    return time.time()


def shield_token():
    body = {"username": os.environ.get("AEGIS_ADMIN_USERNAME", "admin"), "password": os.environ["AEGIS_ADMIN_PASSWORD"]}
    status, resp = call("POST", "/shield/api/v1/auth/login", body)
    if status != 200:
        raise StepFailed(f"shield admin login: HTTP {status} (is AEGIS_ADMIN_PASSWORD the one shield_db was created with?)")
    return {"Authorization": "Bearer " + resp["token"]}


def step3_detected(auth, attackers, started_at):
    def anomaly():
        status, page = call("GET", "/shield/api/v1/anomalies", headers=auth)
        items = (page or {}).get("items", []) if status == 200 else []
        return next((a for a in items if a["serverKey"] == SERVER and a["type"] == "DDOS"
                     and datetime.fromisoformat(a["detectedAt"].replace("Z", "+00:00")).timestamp()
                     >= started_at - 5), None)
    a = wait_for("shield DDOS anomaly on web-01", anomaly, 60)
    missing = set(attackers) - set(a["suspectIps"])
    if missing:
        raise StepFailed(f"anomaly {a['anomalyId']} misses attackers {sorted(missing)}: {a['suspectIps']}")
    log(f"✔ 3. shield detected it ({a['observedValue']} req/s > {a['threshold']}), suspects {sorted(a['suspectIps'])}")
    return a


def step4_one_incident(auth, anomaly):
    def incidents():
        status, items = call("GET", "/commander/api/v1/incidents", headers=auth)   # shield's token works on commander
        found = [i for i in (items or []) if i["anomalyId"] == anomaly["anomalyId"]] if status == 200 else []
        return found or None
    found = wait_for(f"commander incident for {anomaly['anomalyId']}", incidents, 30)
    time.sleep(3)                       # give a duplicate (second replica) the time to appear
    found = incidents()
    if len(found) != 1:
        raise StepFailed(f"{len(found)} incidents for one alert, want exactly 1: {found}")
    log(f"✔ 4. commander opened exactly 1 incident ({found[0]['status']})")


def step5_block(auth, attackers):
    for ip in attackers:
        status, _ = call("POST", "/shield/api/v1/blocklist",
                         {"ip": ip, "serverId": SERVER, "reason": "e2e: block the DDoS", "ttlMinutes": 10}, auth)
        if status != 201:
            raise StepFailed(f"block {ip}: HTTP {status}, want 201")
    m = wait_for(f"{SERVER} back to normal traffic once both attackers are blocked",
                 lambda: (m := metrics()) and m["status"] == "UP" and m["requestsPerSec"] < 400 and m, 30)
    log(f"✔ 5. both attackers blocked in shield → probe dropped them: {SERVER} UP, {m['requestsPerSec']} req/s")


def step6_kill_replica():
    name = f"{PROJECT}-telemetry-app-1"
    subprocess.run(["docker", "kill", name], check=True, capture_output=True)
    codes = [call("GET", "/telemetry/api/v1/servers", headers=TELEMETRY)[0] for _ in range(10)]
    subprocess.run(["docker", "start", name], check=True, capture_output=True)
    # The request in flight at the moment of the crash may fail once (seen: 1 kill in 9 gave one 504 after Nginx's
    # 2 s connect timeout to the dead replica). Every request after it must be answered by the other replica.
    if codes[1:].count(200) != 9 or codes[0] not in (200, 502, 504):
        raise StepFailed(f"with {name} killed, telemetry answered {codes}, want 200 (the first may be 502/504)")
    if codes[0] != 200:
        log(f"  warning: the first request after the kill got {codes[0]} (it went to the dead replica)")
    log(f"✔ 6. {name} killed: {codes.count(200)}/10 requests answered by the other replica (restarted it)")


def cleanup(auth, attackers):
    call("POST", f"/telemetry/api/v1/servers/{SERVER}/chaos/stop", headers=TELEMETRY)
    for ip in attackers:
        call("DELETE", f"/shield/api/v1/blocklist/{ip}", headers=auth)


def main():
    sys.stdout.reconfigure(encoding="utf-8")       # ✔/✖ also on a Windows console (cp1252)
    auth, attackers = None, []
    try:
        step1_apps_up()
        status, scenarios = call("GET", "/telemetry/api/v1/chaos/scenarios", headers=TELEMETRY)
        scenario = next((s for s in scenarios or [] if s["name"] == SCENARIO), None)
        if not scenario:
            raise StepFailed(f"scenario '{SCENARIO}' not found (HTTP {status})")
        attackers = scenario["attackerIps"]
        auth = shield_token()
        for ip in attackers:                       # a previous run may have left them blocked
            call("DELETE", f"/shield/api/v1/blocklist/{ip}", headers=auth)
        started_at = step2_ddos()
        anomaly = step3_detected(auth, attackers, started_at)
        step4_one_incident(auth, anomaly)
        step5_block(auth, attackers)
        step6_kill_replica()
    except StepFailed as e:
        log(f"✖ {e}")
        return 1
    finally:
        if auth:
            cleanup(auth, attackers)
    log("all e2e steps passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
