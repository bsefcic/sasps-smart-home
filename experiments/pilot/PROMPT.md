# Pilot Task Prompt (`toggle-light`)

Copy and paste everything below the horizontal rule verbatim into each fresh session.

---

Implement a new `toggle-light` command in this Smart Home project so that lights can be toggled via both the Java engine contract and the REST API (standalone and inside scenes).

## Functional Specification

1. **Java Contract (`shared/contracts`, package `ro.upb.sasps.smarthome.contracts`):**
   - Add a public record `ToggleLight(String deviceId)` implementing `HomeCommand`, and include it in `HomeCommand`'s `permits` clause.
   - In its compact constructor, validate `deviceId` using `ContractChecks.requireDeviceId(deviceId)` (throwing `IllegalArgumentException` for invalid IDs).

2. **REST / JSON Contract (`server`):**
   - Accept `{"type":"toggle-light","deviceId":"<id>"}` in:
     - `POST /api/v1/commands`
     - `POST /api/v1/scenes/execute` (inside both flat scenes and nested scenes).
   - Enforce strict JSON field validation matching existing commands:
     - Exact fields required: `type` and `deviceId` (missing, null, or extra fields -> `400 INVALID_REQUEST`).
     - `deviceId` must be a string matching `ContractChecks.requireDeviceId` (non-string or invalid syntax -> `400 INVALID_REQUEST`).

3. **Execution & Validation Behavior:**
   - When `deviceId` refers to a known light:
     - Toggle its power state (`false -> true`, `true -> false`).
     - Return success (`executedCommands: 1` for standalone `POST /api/v1/commands`; counts as 1 command in flat and nested scenes).
     - Subsequent `GET /api/v1/home` and the returned `snapshot` reflect the updated state. Interoperates cleanly with `set-light-power` and motion sensor updates.
   - When `deviceId` is syntactically valid but unknown (e.g., `"kitchen-light"`):
     - Return `ErrorCode.UNKNOWN_DEVICE` (HTTP `404`), leaving all device states unchanged.
   - When `deviceId` refers to a known non-light device (e.g., `"living-thermostat"` or `"bedroom-thermostat"`):
     - Return `ErrorCode.INCOMPATIBLE_DEVICE` (HTTP `422`), leaving all device states unchanged.
   - Inside flat and nested scenes:
     - Preserve atomic pre-validation before any command executes: if a `toggle-light` command (or any subsequent command) fails validation, zero commands execute, state remains completely unchanged, and the error includes the appropriate zero-based `commandIndex` (flat) or `commandPath` (nested).
     - Executing `toggle-light` multiple times in a scene (including via repeated `scene-ref` references in nested scenes) toggles the light on each occurrence in execution order.

4. **Tests & Verification:**
   - Follow the architecture and coding style already used in this workspace.
   - Add meaningful unit and integration tests covering `ToggleLight`, engine execution, scene execution, and HTTP error cases.
   - Run `.\mvnw.cmd spotless:apply` and `.\mvnw.cmd clean verify`, and ensure every check passes with zero warnings or failures before concluding. Do not ask follow-up questions.
