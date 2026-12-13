"""Replay the Sprint 2 demo against two freshly started localhost servers."""

import argparse
import json
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen


FIXTURES = (
    Path(__file__).resolve().parents[2] / "acceptance-tests/src/test/resources/fixtures"
)


def require(actual, expected, label):
    if actual != expected:
        raise RuntimeError(f"{label}: expected {expected!r}, got {actual!r}")


def snapshot(bedroom_temp, light_power, living_temp):
    initial = json.loads((FIXTURES / "responses/s1-initial-home.json").read_bytes())
    devices = {device["id"]: device for device in initial["devices"]}
    devices["bedroom-thermostat"]["targetTemperature"] = bedroom_temp
    devices["living-light"]["power"] = light_power
    devices["living-thermostat"]["targetTemperature"] = living_temp
    return initial


def initial_members():
    return [
        {"name": "ana", "role": "owner"},
        {"name": "mihai", "role": "adult"},
        {"name": "ioana", "role": "child"},
    ]


def replay(port, extended):
    transcript = []

    def request(label, method, path, status, payload=None, extra_headers=None):
        data = (
            json.dumps(payload, separators=(",", ":")).encode("utf-8")
            if payload is not None
            else None
        )
        headers = {}
        if data is not None:
            headers["Content-Type"] = "application/json"
        if extra_headers:
            headers.update(extra_headers)
        req = Request(
            f"http://127.0.0.1:{port}/api/v1{path}",
            data=data,
            headers=headers,
            method=method,
        )
        try:
            with urlopen(req, timeout=5) as response:
                actual, body = response.status, json.load(response)
        except HTTPError as error:
            with error:
                actual, body = error.code, json.load(error)
        require(actual, status, label)
        transcript.append((label, actual, body))
        print(f"{label}: {actual} {json.dumps(body, separators=(',', ':'))}", flush=True)
        return body

    def check_exec(label, path, payload, count, state):
        wanted = {"ok": True, "executedCommands": count, "snapshot": state}
        require(request(label, "POST", path, 200, payload), wanted, label)

    def check_scene_error(label, payload, status, code, command_path, state):
        body = request(label, "POST", "/scenes/execute", status, payload)
        require(set(body), {"ok", "error"}, f"{label}: câmpuri răspuns")
        require(body["ok"], False, f"{label}: ok")
        require(body["error"]["code"], code, f"{label}: cod")
        require(body["error"].get("commandPath"), command_path, f"{label}: commandPath")
        require(
            request(f"inventar după {label}", "GET", "/home", 200),
            state,
            f"{label}: stare neschimbată",
        )

    def check_simple_error(label, method, path, status, code, payload=None, headers=None, verify_home=None, verify_members=None):
        body = request(label, method, path, status, payload, headers)
        require(set(body), {"ok", "error"}, f"{label}: câmpuri răspuns")
        require(body["ok"], False, f"{label}: ok")
        require(body["error"]["code"], code, f"{label}: cod")
        if verify_home is not None:
            require(
                request(f"inventar după {label}", "GET", "/home", 200),
                verify_home,
                f"{label}: stare neschimbată",
            )
        if verify_members is not None:
            require(
                request(f"membri după {label}", "GET", "/household/members", 200, extra_headers={"X-Member": "ana"}),
                {"ok": True, "members": verify_members},
                f"{label}: membri neschimbați",
            )

    evening_scene = {
        "name": "evening",
        "commands": [
            {"type": "scene-ref", "sceneId": "warm"},
            {"type": "set-target-temperature", "deviceId": "bedroom-thermostat", "temperature": 18},
            {"type": "scene-ref", "sceneId": "warm"},
        ],
        "scenes": {
            "warm": {"commands": [{"type": "scene-ref", "sceneId": "bedroom"}]},
            "bedroom": {
                "commands": [
                    {"type": "set-target-temperature", "deviceId": "bedroom-thermostat", "temperature": 22.1}
                ]
            },
        },
    }
    direct_cycle_scene = {
        "name": "direct-cycle",
        "commands": [
            {"type": "set-light-power", "deviceId": "living-light", "power": True},
            {"type": "scene-ref", "sceneId": "loop"},
        ],
        "scenes": {
            "loop": {"commands": [{"type": "scene-ref", "sceneId": "loop"}]},
        },
    }

    if extended:
        require(request("health", "GET", "/health", 200), {"status": "UP"}, "health")

    require(request("inventar", "GET", "/home", 200), snapshot(20.0, False, 20.0), "inventar")

    if extended:
        check_exec(
            "confort-16",
            "/sensors/temperature",
            {"sensorId": "living-temperature", "temperature": 16.0},
            1,
            snapshot(20.0, False, 22.0),
        )
        check_exec(
            "confort-prag-21",
            "/sensors/temperature",
            {"sensorId": "living-temperature", "temperature": 21.0},
            0,
            snapshot(20.0, False, 22.0),
        )
        living_temp = 22.0
    else:
        living_temp = 20.0

    # 1. Vendor B + scene imbricate (Composite)
    after_evening = snapshot(22.1, False, living_temp)
    check_exec("scene-evening", "/scenes/execute", evening_scene, 3, after_evening)
    check_scene_error("scene-direct-cycle", direct_cycle_scene, 400, "SCENE_CYCLE", [1, 0], after_evening)

    if extended:
        check_scene_error(
            "scene-missing",
            {
                "name": "missing",
                "commands": [
                    {"type": "set-light-power", "deviceId": "living-light", "power": True},
                    {"type": "scene-ref", "sceneId": "unknown"},
                ],
                "scenes": {},
            },
            400,
            "UNKNOWN_SCENE",
            [1],
            after_evening,
        )
        check_scene_error(
            "scene-indirect-cycle",
            {
                "name": "indirect-cycle",
                "commands": [{"type": "scene-ref", "sceneId": "first"}],
                "scenes": {
                    "first": {"commands": [{"type": "scene-ref", "sceneId": "second"}]},
                    "second": {"commands": [{"type": "scene-ref", "sceneId": "first"}]},
                },
            },
            400,
            "SCENE_CYCLE",
            [0, 0, 0],
            after_evening,
        )
        check_scene_error(
            "scene-depth-six",
            {
                "name": "depth-six",
                "commands": [{"type": "scene-ref", "sceneId": "a"}],
                "scenes": {
                    "a": {"commands": [{"type": "scene-ref", "sceneId": "b"}]},
                    "b": {"commands": [{"type": "scene-ref", "sceneId": "c"}]},
                    "c": {"commands": [{"type": "scene-ref", "sceneId": "d"}]},
                    "d": {"commands": [{"type": "scene-ref", "sceneId": "e"}]},
                    "e": {"commands": [{"type": "set-light-power", "deviceId": "living-light", "power": True}]},
                },
            },
            400,
            "SCENE_LIMIT_EXCEEDED",
            [0, 0, 0, 0, 0],
            after_evening,
        )
        check_scene_error(
            "scene-too-many",
            {
                "name": "too-many",
                "commands": [
                    {"type": "scene-ref", "sceneId": "a"},
                    {"type": "scene-ref", "sceneId": "a"},
                    {"type": "scene-ref", "sceneId": "a"},
                ],
                "scenes": {
                    "a": {
                        "commands": [
                            {"type": "scene-ref", "sceneId": "b"},
                            {"type": "scene-ref", "sceneId": "b"},
                            {"type": "scene-ref", "sceneId": "b"},
                        ]
                    },
                    "b": {
                        "commands": [
                            {"type": "scene-ref", "sceneId": "c"},
                            {"type": "scene-ref", "sceneId": "c"},
                            {"type": "scene-ref", "sceneId": "c"},
                        ]
                    },
                    "c": {
                        "commands": [
                            {"type": "set-light-power", "deviceId": "living-light", "power": True},
                            {"type": "set-light-power", "deviceId": "living-light", "power": False},
                        ]
                    },
                },
            },
            400,
            "SCENE_LIMIT_EXCEEDED",
            [2, 2, 1, 0],
            after_evening,
        )
        check_scene_error(
            "scene-invalid-leaf",
            {
                "name": "invalid-leaf",
                "commands": [
                    {"type": "set-light-power", "deviceId": "living-light", "power": True},
                    {"type": "scene-ref", "sceneId": "warm"},
                ],
                "scenes": {
                    "warm": {"commands": [{"type": "scene-ref", "sceneId": "bedroom"}]},
                    "bedroom": {
                        "commands": [
                            {"type": "set-target-temperature", "deviceId": "bedroom-thermostat", "temperature": 22.25}
                        ]
                    },
                },
            },
            422,
            "INVALID_TEMPERATURE",
            [1, 0, 0],
            after_evening,
        )

    # 2. Senzor de mișcare (Observer)
    after_motion = snapshot(22.1, True, living_temp)
    check_exec("motion-true", "/sensors/motion", {"sensorId": "living-motion", "motion": True}, 1, after_motion)
    check_exec("motion-false", "/sensors/motion", {"sensorId": "living-motion", "motion": False}, 1, after_motion)

    # 3. Moduri Confort / Eco (Strategy)
    require(
        request("mode-eco", "POST", "/automation/temperature-mode", 200, {"mode": "eco"}),
        {"ok": True, "mode": "eco"},
        "mode-eco",
    )
    after_eco = snapshot(22.1, True, 18.0)
    check_exec("eco-16", "/sensors/temperature", {"sensorId": "living-temperature", "temperature": 16.0}, 1, after_eco)
    check_exec("eco-prag-17", "/sensors/temperature", {"sensorId": "living-temperature", "temperature": 17.0}, 0, after_eco)

    if extended:
        check_exec("eco-16-repeat", "/sensors/temperature", {"sensorId": "living-temperature", "temperature": 16.0}, 1, after_eco)
        check_simple_error(
            "temp-wrong-type",
            "POST",
            "/sensors/temperature",
            400,
            "INVALID_REQUEST",
            {"sensorId": "living-temperature", "temperature": "16.0"},
            verify_home=after_eco,
        )
        check_simple_error(
            "temp-invalid-precision",
            "POST",
            "/sensors/temperature",
            422,
            "INVALID_TEMPERATURE",
            {"sensorId": "living-temperature", "temperature": 16.25},
            verify_home=after_eco,
        )
        check_simple_error(
            "temp-unknown-sensor",
            "POST",
            "/sensors/temperature",
            404,
            "UNKNOWN_DEVICE",
            {"sensorId": "missing", "temperature": 16.0},
            verify_home=after_eco,
        )
        check_simple_error(
            "mode-invalid",
            "POST",
            "/automation/temperature-mode",
            400,
            "INVALID_REQUEST",
            {"mode": "invalid"},
            verify_home=after_eco,
        )
        check_exec("eco-still-active", "/sensors/temperature", {"sensorId": "living-temperature", "temperature": 16.0}, 1, after_eco)

    # 4. Membrii casei și roluri (Proxy, fără Singleton)
    members_0 = initial_members()
    require(
        request("members-list-ioana", "GET", "/household/members", 200, extra_headers={"X-Member": "ioana"}),
        {"ok": True, "members": members_0},
        "members-list-ioana",
    )

    if extended:
        check_simple_error(
            "members-missing-header",
            "GET",
            "/household/members",
            400,
            "INVALID_REQUEST",
            verify_members=members_0,
        )
        check_simple_error(
            "members-non-member",
            "GET",
            "/household/members",
            403,
            "ACCESS_DENIED",
            headers={"X-Member": "radu"},
            verify_members=members_0,
        )
        check_simple_error(
            "members-add-denied-mihai",
            "POST",
            "/household/members",
            403,
            "ACCESS_DENIED",
            payload={"name": "radu", "role": "child"},
            headers={"X-Member": "mihai"},
            verify_members=members_0,
        )
    else:
        check_simple_error(
            "members-add-denied-ioana",
            "POST",
            "/household/members",
            403,
            "ACCESS_DENIED",
            payload={"name": "radu", "role": "child"},
            headers={"X-Member": "ioana"},
            verify_members=members_0,
        )

    members_with_radu2 = members_0 + [{"name": "radu2", "role": "child"}]
    require(
        request(
            "members-add-ana",
            "POST",
            "/household/members",
            200,
            {"name": "Radu2", "role": "child"},
            {"X-Member": "ana"},
        ),
        {"ok": True, "members": members_with_radu2},
        "members-add-ana",
    )

    if extended:
        members_ioana_adult = [
            {"name": "ana", "role": "owner"},
            {"name": "mihai", "role": "adult"},
            {"name": "ioana", "role": "adult"},
            {"name": "radu2", "role": "child"},
        ]
        require(
            request(
                "members-role-ioana",
                "PUT",
                "/household/members/ioana",
                200,
                {"role": "adult"},
                {"X-Member": "ana"},
            ),
            {"ok": True, "members": members_ioana_adult},
            "members-role-ioana",
        )
        check_simple_error(
            "members-add-owner-conflict",
            "POST",
            "/household/members",
            409,
            "OWNER_CONSTRAINT",
            payload={"name": "elena", "role": "owner"},
            headers={"X-Member": "ana"},
            verify_members=members_ioana_adult,
        )
        check_simple_error(
            "members-delete-owner-conflict",
            "DELETE",
            "/household/members/ana",
            409,
            "OWNER_CONSTRAINT",
            headers={"X-Member": "ana"},
            verify_members=members_ioana_adult,
        )
        members_without_radu2 = [
            {"name": "ana", "role": "owner"},
            {"name": "mihai", "role": "adult"},
            {"name": "ioana", "role": "adult"},
        ]
        require(
            request(
                "members-delete-radu2",
                "DELETE",
                "/household/members/radu2",
                200,
                extra_headers={"X-Member": "ana"},
            ),
            {"ok": True, "members": members_without_radu2},
            "members-delete-radu2",
        )
        members_transferred = [
            {"name": "ana", "role": "adult"},
            {"name": "mihai", "role": "owner"},
            {"name": "ioana", "role": "adult"},
        ]
        require(
            request(
                "members-transfer-owner",
                "POST",
                "/household/owner",
                200,
                {"name": "mihai"},
                {"X-Member": "ana"},
            ),
            {"ok": True, "members": members_transferred},
            "members-transfer-owner",
        )
        final_members = members_transferred
    else:
        final_members = members_with_radu2

    require(request("inventar-final", "GET", "/home", 200), after_eco, "inventar-final")
    require(
        request("membri-final", "GET", "/household/members", 200, extra_headers={"X-Member": "ana"}),
        {"ok": True, "members": final_members},
        "membri-final",
    )
    return transcript


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--extended", action="store_true", help="include full Sprint 2 acceptance cases")
    args = parser.parse_args()
    print("=== patterns :8080 ===", flush=True)
    patterns = replay(8080, args.extended)
    print("=== baseline :8081 ===", flush=True)
    baseline = replay(8081, args.extended)
    require(baseline, patterns, "echivalență HTTP")
    print("OK: răspunsuri echivalente; starea și membrii au rămas neschimbate după fiecare eroare.")
