# Workspace Instructions

- Language & build: Java 21, Maven Wrapper 3.9.11 (`.\mvnw.cmd` on Windows, `./mvnw` on macOS/Linux).
- Strict compilation: `-Xlint:all -Werror` is enabled; warnings fail the build.
- Formatting: Google Java Format enforced by Spotless (`.\mvnw.cmd spotless:apply` to format, `.\mvnw.cmd spotless:check` to verify).
- Rules:
  - Keep existing public APIs, contracts, and tests passing unless a task explicitly asks to extend them.
  - Follow the coding conventions and structure already present in this workspace.
  - Use standard Java 21 features; do not add Lombok or external frameworks outside the existing Maven dependencies.
  - Do not read or modify files outside this workspace.
  - Before finishing, run `.\mvnw.cmd spotless:apply` and `.\mvnw.cmd clean verify`.
