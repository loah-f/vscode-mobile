# PRoot Android artifact policy (v1)

## Decision

Do not ship a downloaded third-party PRoot executable as a production dependency.
The first supported artifact must be reproducible from reviewed source and must
be pinned by immutable source revision, build-toolchain identity, package
contents and SHA-256 digest.

The upstream release selected for the initial evaluation is **PRoot v5.5.0**,
source commit:

```text
proot-me/proot
25dc6a3134891f98a79f57ce1c2c1b23ff15cad1
```

This is a source pin, not an Android binary pin. The upstream release notes
include an AArch64 cross-compile smoke test, but that alone does not establish
an Android/NDK-compatible executable or validate Android ptrace behavior.

## Candidate build route

1. Start from the exact upstream source commit above.
2. Evaluate the Termux PRoot patch set as a separate, reviewable input. Termux
   describes its repository as an upstream PRoot copy with patches for Termux;
   do not silently substitute its moving default branch for the upstream pin.
3. Build for Android `arm64-v8a` with a pinned Android NDK/toolchain and
   explicit target API. NDK r29 is only a candidate reference: an independent
   Android build project reports using it, but that is not an upstream
   compatibility guarantee.
4. Record every patch, dependency version, compiler flag, environment value,
   source archive digest and build workflow revision.
5. Run upstream tests where feasible, then Android-specific smoke tests on
   supported physical devices.
6. Package the PRoot executable together with every required loader/helper
   file. Do not assume the main executable alone is sufficient.
7. Generate SHA-256 for the final archive and each extracted runtime file.
   Verify the downloaded archive before extraction and verify extracted
   executable/helper files before execution.

## Third-party build reference (not approved for shipping)

`ahmed-alnassif/proot` documents Android builds for several ABIs, NDK r29,
statically linked talloc, SHA-256 release checksums, and a package containing
both `proot` and `loader/`. It says its source is based on the official
Termux repository. This is useful evidence for a possible build layout, but
the repository is independently maintained and currently has a small public
history. Its workflow, source revision, patches, release provenance, checksums
and license obligations must be reviewed before adopting any artifact.

Reference: https://github.com/ahmed-alnassif/proot

## Required artifact manifest fields

A release manifest must contain:

- schema version;
- PRoot upstream version and full commit SHA;
- exact Android patch repository and commit, or an explicit statement that no
  patches were applied;
- NDK revision, target API, compiler and linker versions;
- ABI (`arm64-v8a`);
- package filename, byte length and SHA-256;
- inventory of all files in the package, including loader/helper files, each
  with byte length and SHA-256;
- build workflow revision and build timestamp;
- license and notices inventory.

The lock file `proot-artifact.lock.json` intentionally remains unresolved
until a reviewed Android build has produced a real artifact. Null digests are
not acceptable for installation and must never be replaced with invented
placeholder hashes.

## Runtime integration requirements

- Install the complete verified package into an app-private executable
  location selected by a real-device compatibility test.
- Resolve and pass the loader/helper paths according to the exact PRoot build.
- Avoid downloading an executable and launching it before digest verification.
- Keep the installer closed if a manifest field, digest, ABI, or package member
  is missing or mismatched.
- Keep the Android host responsible for process-tree cleanup and device probe
  lifecycle.
- Preserve upstream license notices and provide corresponding source and
  modifications as required by the applicable GPL terms.

## Release gate

The artifact is **not shippable** until source and patch review, reproducible
build evidence, complete package inventory, SHA-256 verification, Android
instrumentation tests and physical-device probes have all passed.

## Evidence

- Upstream releases: https://github.com/proot-me/proot/releases
- Upstream source/build instructions: https://github.com/proot-me/proot
- Termux patch-set description: https://github.com/termux/proot
- Android build reference (unapproved): https://github.com/ahmed-alnassif/proot
