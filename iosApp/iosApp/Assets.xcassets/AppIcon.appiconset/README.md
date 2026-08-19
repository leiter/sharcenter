# App icon

`AppIcon.png` — 1024×1024, PNG, no alpha, sRGB. Converted from
`playstore/1024x1024.jpeg` (added on `main` in commit `9cc4565`); the asset catalog wants PNG, so
the JPEG is the source of truth and this is the derived copy. Re-derive with:

```sh
sips -s format png playstore/1024x1024.jpeg \
  --out iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png
```

Xcode generates every other size from this one file; the old 20pt/29pt/…/83.5pt matrix is gone.

## Two known problems with the current artwork

Neither blocks a build or a TestFlight upload. Both should be fixed before App Store submission.

1. **It reads "ShareCare"** — the pre-rename name. The app is ShareCenter everywhere else
   (`CFBundleDisplayName`, `PRODUCT_NAME`, the store listing). Review flags icon/metadata name
   mismatches, and it is simply the wrong name.

2. **It is a mockup, not an icon.** The artwork is a *photograph of an app icon*: a rounded square
   floating on a black field, with padding around it and a reflection below. iOS then applies its
   own corner rounding to the whole 1024 square, so the visible glyph ends up small and inset with a
   dark border, and the reflection reads as a smudge along the bottom edge. A real icon fills the
   full square edge to edge and lets the system do the rounding.

The same two problems apply to `playstore/hi_res_icon_512.png` in the Play Store listing.
