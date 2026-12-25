# VSCode Mobile — Christmas Edition 2026

This small seasonal presentation is part of the Android runtime development host.

## Included

- A warm, dark Christmas presentation with a seasonal greeting.
- The existing PRoot and PTY capability probes remain available and retain their original behavior.
- A hidden greeting is revealed after tapping the VSCode Mobile title seven times.

## Scope and safety

This edition changes only the Android host presentation in `MainActivity`. It does not change PRoot arguments, runtime state management, PTY allocation, native code, process cleanup, or the terminal bridge. The greeting is a local UI easter egg and does not access the network or collect data.

## Device validation

Build and install the debug APK on the target Android device, then verify:

1. The Christmas greeting and runtime status are visible.
2. The PRoot probe still runs and reports its real result.
3. The PTY capability probe still runs and reports its real result.
4. Tapping the title seven times reveals the Christmas greeting.
5. The runtime status continues to identify the interactive PTY session and Code OSS workbench as not implemented/not connected when that remains the actual state.

This is a presentation-only milestone; it does not claim that the full editor or an interactive Debian terminal is integrated.
