# VSCode Mobile — Android app and runtime

This directory contains the standalone Android application. It is intentionally
separate from the existing Code - OSS source tree.

## Current milestone

- [x] Create an isolated Android Gradle project.
- [x] Add a minimal native Android entry point.
- [x] Define the interface between the app and a language runtime.
- [ ] Select and integrate the embedded Node.js distribution.
- [ ] Execute a JavaScript file and capture stdout, stderr, and exit code.
- [ ] Connect the runtime to the VSCode Mobile terminal UI.

## Architecture

- **Android shell:** Kotlin application lifecycle, permissions, and app storage.
- **RuntimeEngine:** narrow API for executing source code. It is not an
  unrestricted shell API.
- **JavaScript runtime:** next implementation milestone; must ship Android
  binaries compatible with supported ABIs.
- **Workbench bridge:** later connection between the Code - OSS web UI and
  the native runtime.

## Build prerequisites

- JDK 17
- Gradle 9.6.0
- Android SDK Platform 37

From this directory, after installing the prerequisites:

```sh
gradle assembleDebug
```

The Gradle wrapper has not been generated yet. Once a Gradle installation is
available, generate it with:

```sh
gradle wrapper --gradle-version 9.6.0
```

## Important scope notes

The current app is only a native shell and a runtime contract. It does not
execute JavaScript yet. Node.js embedding, process management, package
installation, terminal emulation, and Code - OSS integration are separate
steps and will be implemented and tested incrementally.
