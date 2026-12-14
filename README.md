# Side Fingerprint FX

Open the folder in Android Studio (Ladybug+), let it sync (it creates the Gradle wrapper), run on a device (overlays do not work well on emulators' lock screens).

## Reality check (read this)
- **Third-party apps cannot observe fingerprint matches.** Only `BiometricPrompt` inside your own app gets results. This app therefore reacts to the *consequences*: `ACTION_SCREEN_ON` (wake) and `ACTION_USER_PRESENT` (keyguard dismissed). `ACTION_USER_PRESENT` is the closest honest proxy for "unlock succeeded".
- **Lock screen:** a `TYPE_APPLICATION_OVERLAY` window is hidden behind a *secure* keyguard on most devices and OEM skins; apps cannot draw over it (this is a security rule, intentionally not bypassed). Expect: SCREEN_ON effect visible only on swipe-lock / no-lock devices or Always-On wake; UNLOCK effect appears right as the home screen/app shows. Never promise an effect *during* biometric matching.
- Broadcasts are registered dynamically (manifest registration of SCREEN_ON/USER_PRESENT is not delivered), hence the foreground service (type `specialUse`, mandatory on API 34+).
- No AccessibilityService is used: it is not needed, and Play policy restricts it to genuine accessibility tools.
- `WAKE_LOCK` is not requested; the app never wakes the screen.
- Overlay is a small non-focusable, non-touchable window (≈1.3×radius wide, 2.6×radius tall) hugging the edge, not full screen: less GPU/battery and no touch interference. Shown only in portrait (calibration is stored for portrait).

## OEM notes
Samsung One UI: Settings > Battery > Background usage limits > remove from "Sleeping/Deep sleeping apps". Xiaomi HyperOS: Autostart ON + Battery saver "No restrictions"; Display pop-up windows while running in background ON. Oppo/Realme ColorOS: Allow auto-launch, Allow background activity, "Display over other apps". Vivo/OnePlus: same pattern. The in-app "Unrestricted battery" row opens the system list.

## Testing
1. Grant overlay (+ notifications) → "Test animation now" draws the real overlay immediately.
2. Cycle all 6 styles in the preview; toggle battery mode and compare smoothness/GPU (Developer options > Profile GPU rendering).
3. Calibrate: drag on the phone mock; compare with the physical button (use nudge buttons for ±0.2%).
4. Trigger test: enable service, set trigger "Unlock", lock + unlock; then "Screen wake".
5. Rotation: effect is skipped in landscape by design; verify no crash and no stuck overlay (screen off removes it).
6. Cutouts/gesture bars: window uses `FLAG_LAYOUT_NO_LIMITS` + cutout mode ALWAYS, so Y is relative to the physical screen top.
7. Lifecycle: stop via notification "Stop" action, swipe app away, reboot (BootReceiver restarts if enabled); check with `adb shell dumpsys window windows | grep FingerprintFx` that no overlay leaks.
