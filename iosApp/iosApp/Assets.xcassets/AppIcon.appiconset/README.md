# App icon

`AppIcon.png` — 1024×1024, PNG, sRGB, **no alpha** (App Store Connect rejects an icon with alpha).
Xcode generates every other size from this one file.

It is rendered, not drawn by hand: the source is `playstore/icon/render_icon.swift` (CoreGraphics,
no dependencies). Re-render with:

```sh
swift playstore/icon/render_icon.swift iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png
swift playstore/icon/render_icon.swift playstore/hi_res_icon_512.png 512
```

The artwork fills the square edge to edge with no rounding and no text. iOS applies its own corner
mask, and the app's name belongs in the store listing, not in the glyph. It keeps the identity of the
earlier mockup (two interlinked chain links in teal→violet, a bookmark ribbon, near-black field),
which was replaced because it read "ShareCare" and was a picture *of* an icon (padding, a frame, a
reflection) rather than an icon.
