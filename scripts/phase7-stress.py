#!/usr/bin/env python3
"""Launch the dedicated dev server and run the Phase 7 concurrent-caster stress command.

Requires a JDK 25 in JAVA_HOME (or at ~/.local/jdk25) because Fabric Loom 1.19
uses a JDK 25 Gradle JVM. The script temporarily enables RCON in the ignored
run/server.properties, runs /voicesorcery debug stress <seconds> <casters>
[scenario] through RCON, waits for its PASS/FAIL result, stops the server, and
restores the properties file. Scenarios are mixed (default), multi_zone,
beam_heavy, and trigger_heavy.

Defaults are 30 seconds and 8 casters for a quick automated gate; use
`python3 scripts/phase7-stress.py 900 8` for the full 15-minute soak and
optionally start Spark in-game (/spark profiler start) while it runs.
"""

from __future__ import annotations

import json
import os
import re
import socket
import struct
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RUN_DIR = ROOT / "run"
PROPERTIES = RUN_DIR / "server.properties"
LATEST_LOG = RUN_DIR / "logs" / "latest.log"
RUN_LOG = ROOT / "build" / "phase7-stress-server-run.log"

RCON_HOST = "127.0.0.1"
RCON_PORT = 25579
RCON_PASSWORD = "vsphase7-stress"


def log(message: str) -> None:
    print(f"[phase7-stress] {message}", flush=True)


class RconError(RuntimeError):
    pass


class Rcon:
    def __init__(self, host: str, port: int, password: str, timeout: float = 5.0) -> None:
        self.sock = socket.create_connection((host, port), timeout)
        self.request_id = 0
        self._send(3, password)
        response = self._recv()
        if response is None:
            raise RconError("no auth response")
        request_id, _, _ = response
        if request_id == -1:
            raise RconError("RCON authentication failed")

    def _send(self, packet_type: int, body: str) -> None:
        self.request_id += 1
        encoded = body.encode("utf-8") + b"\0\0"
        packet = struct.pack("<iii", len(encoded) + 8, self.request_id, packet_type) + encoded
        self.sock.sendall(packet)

    def _recv(self):
        header = self._recv_exact(4)
        if not header:
            return None
        length = struct.unpack("<i", header)[0]
        data = self._recv_exact(length)
        if not data or len(data) < 8:
            return None
        request_id, packet_type = struct.unpack("<ii", data[:8])
        body = data[8:-2].decode("utf-8", errors="replace")
        return request_id, packet_type, body

    def _recv_exact(self, length: int) -> bytes:
        data = b""
        while len(data) < length:
            chunk = self.sock.recv(length - len(data))
            if not chunk:
                break
            data += chunk
        return data

    def command(self, command: str) -> str:
        self.sock.settimeout(5.0)
        self._send(2, command)
        output = ""
        while True:
            self.sock.settimeout(0.35)
            try:
                packet = self._recv()
            except socket.timeout:
                break
            if packet is None:
                break
            output += packet[2]
        return output

    def close(self) -> None:
        try:
            self.sock.close()
        except OSError:
            pass


def wait_for_server(process: subprocess.Popen, timeout: float = 120.0) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"server process exited early with code {process.returncode}")
        if LATEST_LOG.exists():
            try:
                text = LATEST_LOG.read_text(errors="replace")
            except OSError:
                text = ""
            if "Done (" in text and "RCON running on" in text:
                return
        time.sleep(0.5)
    raise RuntimeError("timed out waiting for dedicated server startup")


def connect_rcon(timeout: float = 30.0) -> Rcon:
    deadline = time.time() + timeout
    last_error = None
    while time.time() < deadline:
        try:
            return Rcon(RCON_HOST, RCON_PORT, RCON_PASSWORD)
        except OSError as exception:
            last_error = exception
            time.sleep(0.5)
    raise RuntimeError(f"could not connect to RCON: {last_error}")


def configure_run_properties(original: str) -> str:
    lines = original.splitlines()
    replacements = {
        "enable-rcon": "true",
        "rcon.password": RCON_PASSWORD,
        "rcon.port": str(RCON_PORT),
        "pause-when-empty-seconds": "0",
    }
    seen = set()
    changed = []
    for line in lines:
        if "=" in line and not line.lstrip().startswith("#"):
            key, _ = line.split("=", 1)
            if key in replacements:
                changed.append(f"{key}={replacements[key]}")
                seen.add(key)
                continue
        changed.append(line)
    for key, value in replacements.items():
        if key not in seen:
            changed.append(f"{key}={value}")
    return "\n".join(changed) + "\n"



def enable_debug_config():
    """Temporarily enable the operator debug subtree for this selftest and return the previous file text."""
    config_path = RUN_DIR / "config" / "voicesorcery" / "server.json"
    original = config_path.read_text() if config_path.exists() else None
    try:
        data = json.loads(original) if original else {}
        if not isinstance(data, dict):
            data = {}
    except ValueError:
        data = {}
    data["debugCommandsEnabled"] = True
    config_path.parent.mkdir(parents=True, exist_ok=True)
    config_path.write_text(json.dumps(data, indent=2) + "\n")
    return original


def restore_debug_config(original):
    config_path = RUN_DIR / "config" / "voicesorcery" / "server.json"
    try:
        if original is None:
            if config_path.exists():
                config_path.unlink()
        else:
            config_path.write_text(original)
    except OSError:
        pass

def main() -> int:
    args = sys.argv[1:]
    spark = "--spark" in args
    args = [arg for arg in args if arg != "--spark"]
    scenario = "mixed"
    if "--scenario" in args:
        index = args.index("--scenario")
        if index + 1 >= len(args):
            log("usage: phase7-stress.py [seconds casters] [--scenario mixed|multi_zone|beam_heavy|trigger_heavy]")
            return 2
        scenario = args[index + 1].lower()
        del args[index:index + 2]
    for value in list(args):
        if value.startswith("--scenario="):
            scenario = value.split("=", 1)[1].lower()
            args.remove(value)
    if scenario not in ("mixed", "multi_zone", "beam_heavy", "trigger_heavy"):
        log("scenario must be one of mixed, multi_zone, beam_heavy, trigger_heavy")
        return 2
    if len(args) == 0:
        seconds, casters = 30, 8
    elif len(args) == 2:
        try:
            seconds, casters = int(args[0]), int(args[1])
        except ValueError:
            log("usage: phase7-stress.py [seconds casters] [--scenario mixed|multi_zone|beam_heavy|trigger_heavy]")
            return 2
    else:
        log("usage: phase7-stress.py [seconds casters] [--scenario mixed|multi_zone|beam_heavy|trigger_heavy]")
        return 2
    if not (5 <= seconds <= 900) or not (1 <= casters <= 16):
        log("seconds must be 5-900 and casters must be 1-16")
        return 2

    if not (RUN_DIR / "eula.txt").exists() or "eula=true" not in (RUN_DIR / "eula.txt").read_text(errors="replace").lower():
        log("run/eula.txt must accept the Minecraft EULA (eula=true) before running the dev server")
        return 2
    if not PROPERTIES.exists():
        log("run/server.properties is missing; start ./gradlew runServer once or copy the default server properties")
        return 2

    run_log = RUN_LOG
    run_log.parent.mkdir(parents=True, exist_ok=True)
    original_config = enable_debug_config()
    original_properties = PROPERTIES.read_text()
    PROPERTIES.write_text(configure_run_properties(original_properties))

    environment = os.environ.copy()
    if not environment.get("JAVA_HOME"):
        default_jdk = Path.home() / ".local" / "jdk25"
        if default_jdk.exists():
            environment["JAVA_HOME"] = str(default_jdk)
        else:
            log("JAVA_HOME is not set; set it to a JDK 25 installation")
            PROPERTIES.write_text(original_properties)
            restore_debug_config(original_config)
            return 2

    process = None
    rcon = None
    result = 1
    try:
        with run_log.open("wb") as log_handle:
            process = subprocess.Popen(
                [str(ROOT / "gradlew"), "runServer", "--console=plain"],
                cwd=ROOT,
                env=environment,
                stdin=subprocess.DEVNULL,
                stdout=log_handle,
                stderr=subprocess.STDOUT,
            )
            log(f"starting dedicated server for stress test (scenario={scenario}, {seconds}s, {casters} casters)")
            wait_for_server(process)
            rcon = connect_rcon()
            if spark:
                log("starting Spark profiler")
                spark_start = rcon.command(f"spark profiler start --timeout {seconds + 180}")
                log(spark_start.strip() or "(no spark start response)")
            log("server ready; starting cast stress test")
            started = rcon.command(f"voicesorcery debug stress {seconds} {casters} {scenario}")
            log(started.strip() or "(no start response)")

            deadline = time.time() + seconds + 300.0
            status_text = ""
            while time.time() < deadline:
                time.sleep(2.0)
                status_text = rcon.command("voicesorcery debug stress status").strip()
                if "done PASS" in status_text or "done FAIL" in status_text:
                    break
            else:
                raise RuntimeError(f"stress test timed out; last status: {status_text}")

            log(status_text)
            if spark:
                spark_stop = rcon.command("spark profiler stop")
                capture_url = None
                spark_deadline = time.time() + 30.0
                while time.time() < spark_deadline:
                    log_text = LATEST_LOG.read_text(errors="replace") if LATEST_LOG.exists() else ""
                    match = re.search(r"https://spark\.lucko\.me/(?!docs/)[A-Za-z0-9]+", log_text)
                    if "Profiler stopped & upload complete!" in log_text and match:
                        capture_url = match.group(0)
                        break
                    time.sleep(0.5)
                log("Spark capture: " + (capture_url or spark_stop.strip() or "(pending or unavailable)"))
            if "done PASS" not in status_text:
                raise RuntimeError(f"stress test failed: {status_text}")

            log_text = LATEST_LOG.read_text(errors="replace") if LATEST_LOG.exists() else ""
            if "[phase7-stress] RESULT PASS" not in log_text:
                raise RuntimeError("log did not contain the RESULT PASS marker")
            if "VoiceSorcery client initializing" in log_text:
                raise RuntimeError("client entrypoint was loaded on the dedicated server")
            checks = re.search(r"\[phase7-stress\] RESULT PASS checks=(\d+)", log_text)
            if not checks:
                raise RuntimeError("could not read the PASS check count from the log")
            if "graphCasts=0" in log_text or "maxCastInstances=" not in log_text:
                raise RuntimeError("stress log did not report schema-2 graph cast activity")
            if "shoutCasts=0" in log_text or f"scenario={scenario}" not in log_text:
                raise RuntimeError("stress log did not report Shout/scenario activity")
            log(f"PASS: dedicated-server Phase 7 cast stress test ({scenario}) passed {checks.group(1)} checks")
            log("  graph/legacy stress metrics present; zero-leak checks enforced by PASS marker")
            result = 0
    except Exception as exception:  # noqa: BLE001
        log(f"FAIL: {exception}")
        if LATEST_LOG.exists():
            try:
                lines = LATEST_LOG.read_text(errors="replace").splitlines()
                for line in lines[-40:]:
                    print("  " + line, file=sys.stderr)
            except OSError:
                pass
        result = 1
    finally:
        if rcon is not None:
            try:
                rcon.command("stop")
            except Exception:  # noqa: BLE001
                pass
            rcon.close()
        if process is not None:
            try:
                process.wait(timeout=35)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
        PROPERTIES.write_text(original_properties)
        restore_debug_config(original_config)
    return result


if __name__ == "__main__":
    sys.exit(main())
