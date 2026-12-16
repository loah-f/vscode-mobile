# Termux PRoot Android Compatibility Review

Date: 2026-12-16

## Scope and pinned references

This is a source-level review, not an imported patch set and not a build
or device validation.

- Upstream baseline: `proot-me/proot`
  commit `25dc6a3134891f98a79f57ce1c2c1b23ff15cad1` (release v5.5.0).
- Termux comparison tree: `termux/proot`
  commit `313522956f1b189a231ae26e06b345c323eb8f44`.
- The Termux README explicitly describes its repository as a copy of
  upstream PRoot with patches for Termux. Its AGENTS.md also says it is
  not synchronized with upstream. Therefore this comparison must not be
  treated as a clean, commit-by-commit patch series.

## Findings

### 1. Android ashmem/memfd compatibility

The Termux tree contains
`src/extension/ashmem_memfd/ashmem_memfd.c`, compiled only for
Android/Bionic. It provides an extension for `memfd_create` and
ashmem-backed file behavior, including translating relevant operations
and obtaining ashmem size through ioctl when required.

The Termux CLI has an Android-only option handler to initialize this
extension. Its makefile includes the extension source. The pinned
upstream v5.5.0 tree does not contain this Android extension or its
corresponding CLI handler.

Assessment: potentially relevant to Android guest workloads, but it is
not a prerequisite proven for the initial Debian shell. Do not import
without defining the required behavior, checking kernel/API availability,
and adding focused tests. The extension has runtime probing and syscall
chaining behavior that needs careful review.

### 2. Android terminal ioctl compatibility

Termux `src/syscall/enter.c` contains an Android-specific workaround
for a terminal ioctl value: it uses a literal because the Termux build
environment patches the `TCSAFLUSH` definition.

Assessment: this is a narrow Android/Bionic compatibility workaround.
It should be considered only if our NDK/Bionic build demonstrates the
same macro or ioctl mismatch. Do not copy the literal preemptively.

### 3. Ptrace and seccomp behavior on Android kernels

Termux `src/tracee/event.c` contains Android-specific handling and
comments for older Android kernels that may silently accept unknown
ptrace option bits. The same file also contains seccomp/ptrace event
handling intended to keep syscall interception working.

Assessment: this is high-risk runtime behavior, not a generic build
patch. We must validate the exact code against our supported Android
kernel range and device sandbox. A successful Linux-host build is not
evidence that ptrace works on Android.

### 4. Additional Termux-specific build and runtime changes

The Termux makefile includes a wider set of objects and configuration
switches than the pinned upstream makefile, including extensions such
as `sysvipc`, `mountinfo`, `hidden_files`, `port_switch`,
`link2symlink`, and the Android ashmem/memfd extension. It also
supports optional `libandroid-shmem`.

Assessment: these are not one indivisible Android patch. Each feature
has its own guest compatibility and dependency implications. The
initial VSCode Mobile runtime should keep the feature set minimal and
add components only against concrete requirements and tests.

## Decision for VSCode Mobile

1. Keep the upstream v5.5.0 commit as the current experimental baseline.
2. Do not replace it wholesale with the Termux fork: the fork is a
   separately maintained codebase with a broad set of changes and no
   clean synchronization guarantee.
3. Do not cherry-pick or copy the Android-specific code yet.
4. Treat ashmem/memfd, ioctl compatibility, ptrace/seccomp handling,
   and other Termux extensions as separate review items.
5. Before shipping any PRoot binary, build with the selected NDK,
   inspect all linked/runtime dependencies, and run the probe plus
   representative Debian guest tests on physical Android devices.
6. Keep the current artifact lock unresolved and non-shippable until
   toolchain hashes, build output, provenance, and device tests are
   independently verified.

## Validation status

- Source files inspected at the two pinned references: yes.
- Clean patch series reconstructed: no.
- Termux changes imported: no.
- PRoot compiled in this review: no.
- PRoot tested on Android in this review: no.

This review is intended to prevent an unsafe wholesale fork substitution,
not to claim that upstream PRoot v5.5.0 is already Android-ready.
