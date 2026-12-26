# App icon

`AppIcon.png` — 1024×1024, PNG, no alpha, sRGB. Converted from
`playstore/1024x1024.jpeg` (added on `main` in commit `9cc4565`); the asset catalog wants PNG, so
the JPEG is the source of truth and this is the derived copy. Re-derive with:

```sh
sips -s format png playstore/1024x1024.jpeg \
  --out iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png
```

Xcode generates every other size from this one file; the old 20pt/29pt/…/83.5pt matrix is gone.

## "ShareCare" on a ShareCenter app — kept on purpose

The artwork still reads "ShareCare", the pre-rename name. That is a deliberate choice (2026-12-26):
this is the established icon, the same as the Android launcher's, and the mismatch with the app name
is accepted.

A redrawn, text-free icon was tried in build 3 and reverted (see `git log` for `render_icon.swift`).
If App Review ever objects to the icon/name mismatch, that commit is the starting point.
