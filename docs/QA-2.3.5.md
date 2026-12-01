# KeenWG 2.3.5 verification

## Local regression checks

- 416 JVM tests passed, with no failures or skipped tests.
- Android lint completed with 0 errors (57 existing warnings); locale parity, UI resources and FileProvider policy checks passed.
- Debug app and instrumentation APKs built successfully.
- 21 Android instrumentation tests passed on an isolated API 35 x86_64 emulator (1080×2340, 480 dpi), including the final background-capture correction.

## Rendering coverage

- All 15 application screens rendered in light, dark and 2× font-scale modes, using their unpaired states.
- Loaded Overview, Servers and Rules use synthetic data to assert stable content bounds while refresh requests are pending. XKeen controls preserve their bounds for both owner and viewer roles.
- Re-selecting a tab preserves its back-stack entry and state; Overview shortcut restoration remains covered.
- Glass tests verify blur, backdrop updates, top/bottom highlights, native disabled behavior and menu clearance. The real Access screen checks the Add device button above navigation and rejects the dark inner plate previously caused by transparent backdrop capture.
- Screenshots were inspected in addition to automated assertions. The final complete run took 54.896 seconds.

## Limits and safety

The emulator was unpaired, with Wi-Fi and mobile data disabled. No live router, keys, settings or services were changed. No physical-phone test is claimed. Populated-data fixtures do not cover every possible app state.

An earlier repeat run stopped because the emulator host graphics process crashed with an invalid color-buffer error. The final complete run passed after restarting the emulator with Vulkan disabled. No application exception was reported by that interrupted run.

## Release

The tag workflow repeats Android and Companion checks, builds the signed APK and verifies the signed embedded Companion bundle before publishing. Companion source code is unchanged; these UI fixes work with Companion 2.3.3 without a router restart.
