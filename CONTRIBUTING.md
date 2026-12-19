# Contributing to IZEM

Thanks for your interest in improving **IZEM**!

## Guidelines

1. **Preserve offline-first behavior:** Embedded tags, lyrics, and album notes must always be checked before any online lookup.
2. **Keep pure JVM logic testable:** Avoid Android framework dependencies (`android.graphics.Color`, `org.json`, `Uri`) inside parsers and calculation helpers so unit tests run fast without Robolectric.
3. **Verify before opening a PR:**
   ```bash
   ./gradlew testDebugUnitTest assembleDebug --console=plain
   ```
   All unit tests must pass (`0` failures, `0` errors).
4. **Stay Win.apk compatible:** Never pass raw `Bitmap` bytes via `MediaSession` Parcels—use `setArtworkUri(...)`.

## Pull Requests

- Keep changes focused and modular.
- Describe what changed, why, and include screenshots for UI updates when possible.
