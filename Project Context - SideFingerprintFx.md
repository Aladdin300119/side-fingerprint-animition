# Project Context: SideFingerprintFx

## 1. Overview & Repository
- **App Name:** SideFingerprintFx
- **GitHub Repo:** `Aladdin300119/side-fingerprint-animition`
- **Platform:** Android
- **Goal:** Add customizable animation effects around/next to the side-mounted fingerprint scanner triggered reliably on device unlock or screen wake events.

## 2. Core Architecture & Key Technical Components
- **Overlay Rendering:** Uses a `Foreground Service` with `TYPE_APPLICATION_OVERLAY` to draw animations over other apps / lockscreen wake events.
- **Trigger & Lifecycle Management:** Uses Android lifecycle handling, `Foreground Service`, and `Accessibility Service` to detect unlock / screen wake events reliably.
- **UI & Visual Effects:**
  - Liquid Glass UI
  - Water ripple effects
- **Performance & Power Optimization:**
  - 30 FPS capping
  - Smart power modes
  - GPU/CPU rendering delegation
  - Proper notification management for the foreground service

## 3. Current Known Issue (Priority #1)
- **GitHub Actions CI Failure:** The `"Build Debug APK"` workflow has been failing repeatedly (notable recent failures around Dec 14–15, 2026).
- **Immediate Task:** Inspect the repository structure, Gradle files, workflow YAML under `.github/workflows/`, and the latest build logs to fix the build error so `"Build Debug APK"` passes cleanly.

## 4. Working Guidelines for Codex
- Always inspect only relevant files first instead of scanning everything unnecessarily.
- Keep changes minimal and focused on one task at a time (e.g., fix CI build first, then refine animation/service logic).
- Prioritize stability, low battery consumption, and maintaining the 30 FPS cap.
- After fixing any bug or feature, explain what changed and run/verify the Gradle build if available.