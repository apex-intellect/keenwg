# 2.3.3 resilience verification

## Local checks

- 406 Android JVM tests passed, including foreground/network recovery reads, cancelled requests, stale versions, uncertain activation and no replayed mutations.
- Android lint: 0 errors, 57 warnings. Debug APK, locale resources, UI resources and FileProvider policy checks passed.
- All Companion Go packages passed `go test -race ./...` and `go vet ./...`. The final changed packages were rerun after the bounded request queue was added.
- The Companion cross-build for Linux ARM64 passed.
- Installer and watchdog shell tests passed using isolated local fixtures.
- The new catalog regression reproduced two active entries before the fix and passed afterwards. Independent WireGuard selection is preserved.
- Authenticated passive health, bounded sanitized history, command timeout/cooldown, waiting cancellation and support-report bounds have regression coverage.

## Release gates

The tag workflow rebuilds and signs Companion 2.3.3, verifies its update signature, stages that exact bundle into the APK, reruns tests and vulnerability checks, signs the APK and verifies the established APK signing certificate before publication. The repository's baseline Companion asset is not the release payload; the workflow replaces it before packaging.

## Limits and safety

No production-router writes, service restarts, firmware changes or live stall reproduction were used to validate these changes. No new on-device/emulator run was performed for this release. Network callback behavior was build/lint checked; recovery-state transitions were unit tested.

The underlying NDM stall trigger remains unproven. Companion's request gate is process-local; the separate Collector retains its existing two-second timeout and 60–300-second failure backoff. Public liveness checks intentionally do not fail just because NDM is unavailable, avoiding a watchdog-driven restart loop.
