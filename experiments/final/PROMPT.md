Add a third temperature mode, night, to the existing Java and HTTP APIs. Support
TemperatureMode.NIGHT and POST /api/v1/automation/temperature-mode with {"mode":"night"}
returning HTTP 200 and {"ok":true,"mode":"night"}. Update OpenAPI.
Selection persists for the session and never changes the target by itself.
On each valid living-temperature reading strictly below 19.0°C in night mode,
set living-thermostat to 19.5°C and report one executed command even on repeats.
At or above 19.0°C keep the target and report zero. Never change other devices.
Open-window protection takes precedence (10.0°C, no heating commands).
Closing the window does not heat; resume the selected mode on the next reading.
Preserve existing behavior, including comfort by default, eco, validation,
case-sensitive mode names and no state changes on errors. Add regression tests.
Use only this project and local build tools. Return the complete updated project.
