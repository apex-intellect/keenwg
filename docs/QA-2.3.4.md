# KeenWG 2.3.4 verification

## Regression coverage

The new tests reproduced three failures before the fix: a separately imported active gRPC key was rejected, passive unknown or stale router health degraded the connection, and a recovered but stale check retained the warning.

After the fix, all 411 Android JVM tests passed with no failures or errors. Coverage includes repeated overview refreshes, confirmed management failure and recovery, XKeen status-read failures, valid owned identifiers, malformed identifiers, and rejection of owned keys by the legacy mutation endpoint.

## Local checks

Android lint, locale parity, UI resource checks, FileProvider policy checks and the debug APK build passed. No router settings, services, keys or running processes were changed. No additional device or emulator session was used for this patch.

## Release checks

The tag workflow rebuilds version 2.3.4, reruns Android and Companion checks, signs the release APK with the established certificate, and verifies the signed embedded Companion bundle before publication. These Android fixes are compatible with Companion 2.3.3; its source code is unchanged in this patch.
