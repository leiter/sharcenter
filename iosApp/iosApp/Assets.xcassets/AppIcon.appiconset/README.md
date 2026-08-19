# App icon — not yet supplied

Drop a single **1024×1024 PNG** in this folder and add its name to `Contents.json` as
`"filename": "<name>.png"` in the one image entry. Xcode derives every other size from it; the old
20pt/29pt/…/83.5pt matrix is no longer needed.

What Apple enforces at upload:

- PNG, **no alpha channel**, no transparency — an icon with alpha is rejected outright
- flattened, no layers, sRGB or Display P3
- exactly 1024×1024, **square corners** (iOS applies the rounding itself)

The set is deliberately left empty rather than filled with a stand-in. An empty set still builds
and runs; it fails loudly at App Store upload, which is the right place to find out. A plausible
looking placeholder is the version that gets shipped by accident.

**Do not reuse `playstore/hi_res_icon_512.png`.** It is 512px, it has an alpha channel, it is a
3D product *mockup* (drop shadow, reflection, letterboxed black bands) rather than a flat icon, and
it still reads **"ShareCare"** — the pre-rename name. The Play Store listing needs a new icon too.
