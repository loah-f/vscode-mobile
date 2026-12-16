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
3. Build for Android `arm64-v8a` with Android NDK r30 LTS and explicit
   target API 29. The experimental workflow verifies the NDK archive against
   Google's published SHA-1, then records a locally computed SHA-256 for
   provenance (the computed SHA-256 is not represented as a vendor checksum).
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


## Review of the Android build reference

The reference workflow was inspected at repository commit
`ahmed-alnassif/proot@bf5470c42baa40354616ea4c52c0884c1a62ebed`.
It confirms useful implementation details (Android NDK r29, aarch64 target,
static talloc 2.4.3, and packaging of `proot`, `loader` and `loader-m32`).
However, it is **not approved as our production build pipeline** because:

- it checks out `termux/proot` from the moving `master` branch with shallow
  history, rather than an immutable source commit;
- the workflow uses mutable action version tags rather than commit-SHA pins;
- its target API is 24, while this project targets Android 10 / API 29 or newer;
- the build release name is derived from the current Termux master commit, not
  from a declared upstream PRoot release/source lock;
- the shown workflow downloads NDK and talloc archives without verifying
  published archive checksums in the workflow;
- its generated checksum file protects the resulting ZIP against accidental
  corruption only when the checksum file itself is obtained through a trusted
  channel; it does not establish source provenance or signed release identity.

The workflow is therefore a technical reference, not an artifact source to
consume. Our implementation should pin source and actions, raise the target
API to the project's supported baseline, verify toolchain/dependency inputs,
and publish provenance alongside the binary package.


## Experimental build workflow added

The repository now contains
`.github/workflows/build-proot-android-arm64.yml`. It is a manual,
non-release experiment that:

- fetches the immutable upstream PRoot commit recorded above;
- targets `arm64-v8a` with Android API 29;
- builds talloc and then PRoot/loader using an Android NDK cross-toolchain;
- verifies the NDK archive against Google's published SHA-1 and verifies the
  Talloc source tarball using Samba's detached GPG signature and pinned primary
  key fingerprint; locally computed SHA-256 values are recorded for provenance;
- checks the ELF machine type of the main PRoot and loader binaries;
- creates a package manifest and SHA-256 inventory; and
- uploads a short-lived GitHub Actions artifact, never a GitHub Release.

### Build-input verification

The workflow no longer requires manually supplied repository checksum
variables. It uses the vendor-published NDK r30 Linux archive SHA-1
(`5107f898313790e449e87eee2183d9a20602dee9`) and verifies the Talloc 2.4.3
detached signature against the Samba distribution key fingerprint
`81F5E2832BD2545A1897B713AA99442FB680B620`. It also computes SHA-256 for
downloaded inputs and records the Talloc archive digest in build provenance;
these locally computed digests are not substitutes for vendor authentication.

The Samba FAQ specifies that release signatures are checked against the
uncompressed tarball. The workflow therefore decompresses the downloaded
Talloc archive and verifies the detached signature over that tar file.

### Known limitations

This workflow is an initial build experiment, not a reproducible production
pipeline. It uses a GitHub-hosted Ubuntu runner, does not yet pin the runner
image by digest, and deliberately starts with unpatched upstream PRoot. It may
fail until Android-specific source changes are identified and reviewed. The
NDK archive URL/version and the talloc release archive must be checked against
the official vendor release metadata before use.

A successful build only proves that the workflow produced ARM64 ELF files. It
does not prove runtime compatibility, correct loader behavior, process cleanup,
or PRoot support on Android devices. The artifact must not be wired into the
installer or shipped to users until all release gates above pass.


## Termux Android source review

A separate source-level comparison is recorded in
`android-runtime/TERMUX-PROOT-ANDROID-REVIEW.md`.

The comparison pins Termux source to
`termux/proot@313522956f1b189a231ae26e06b345c323eb8f44` and compares
it with the upstream v5.5.0 baseline above. It identifies Android-specific
ashmem/memfd handling, a terminal ioctl workaround, ptrace/seccomp behavior
for Android kernels, and additional Termux extensions/build options.

No Termux code has been imported. The Termux repository describes itself as
a separately patched copy that is not synchronized with upstream, so it is
not safe to treat the entire fork as a drop-in replacement or as a clean
patch series. Each candidate change requires an isolated rationale and
Android-focused tests before adoption.

This review is source inspection only: no PRoot compilation or Android
device validation was performed. The artifact lock remains unresolved and
non-shippable.
