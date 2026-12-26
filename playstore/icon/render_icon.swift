// Renders the ShareCenter app icon: a 1024x1024, opaque, sRGB PNG that fills the square edge to edge.
// The platform applies its own mask (iOS superellipse, Android adaptive shape), so nothing here is
// rounded and there is no text — the name lives in the store listing, not in the glyph.
//
//   swift playstore/icon/render_icon.swift <out.png> [size]
//
// Same visual identity as the old ShareCare mockup: two interlinked chain links in a teal→purple
// gradient and a bookmark ribbon, on a near-black field.
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let args = CommandLine.arguments
guard args.count >= 2 else {
    FileHandle.standardError.write("usage: render_icon.swift <out.png> [size]\n".data(using: .utf8)!)
    exit(2)
}
let outPath = args[1]
let size = args.count >= 3 ? Int(args[2])! : 1024
let S = CGFloat(size)

let space = CGColorSpace(name: CGColorSpace.sRGB)!
// noneSkipLast: no alpha channel — App Store Connect rejects an icon with alpha.
let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0,
                    space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!

func rgb(_ hex: UInt32, _ a: CGFloat = 1) -> CGColor {
    CGColor(colorSpace: space, components: [
        CGFloat((hex >> 16) & 0xFF) / 255, CGFloat((hex >> 8) & 0xFF) / 255, CGFloat(hex & 0xFF) / 255, a,
    ])!
}
func gradient(_ colors: [CGColor]) -> CGGradient {
    CGGradient(colorsSpace: space, colors: colors as CFArray, locations: nil)!
}

// Work in a 1024-unit, top-left-origin space regardless of output size.
ctx.scaleBy(x: S / 1024, y: S / 1024)
ctx.translateBy(x: 0, y: 1024)
ctx.scaleBy(x: 1, y: -1)

// Background: near-black with a faint violet glow behind the glyph.
ctx.setFillColor(rgb(0x07060D))
ctx.fill(CGRect(x: 0, y: 0, width: 1024, height: 1024))
ctx.drawRadialGradient(gradient([rgb(0x2A1F4D), rgb(0x07060D)]),
                       startCenter: CGPoint(x: 540, y: 560), startRadius: 0,
                       endCenter: CGPoint(x: 540, y: 560), endRadius: 560, options: [])

// Chain links. Built in a local frame along the x axis, then rotated so the chain runs from lower
// left to upper right. Each link is a capsule outline; the two overlap by their end caps, whose arcs
// cross at two points — one is drawn A-over-B and the other B-over-A, which is what reads as linked.
let halfLength: CGFloat = 220     // centre to end of the capsule's centreline
let radius: CGFloat = 110         // cap radius = half the capsule's centreline width
let stroke: CGFloat = 56
let offset: CGFloat = 172         // each link's centre from the chain's centre (caps overlap by a lens)

func capsule(centerX cx: CGFloat) -> CGPath {
    let rect = CGRect(x: cx - halfLength, y: -radius, width: halfLength * 2, height: radius * 2)
    return CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil)
}

let linkA = capsule(centerX: -offset)   // lower left: violet
let linkB = capsule(centerX: offset)    // upper right: teal
let colorsA = [rgb(0xC08BFF), rgb(0x7D5CFF)]
let colorsB = [rgb(0x63F2CE), rgb(0x4AA8E8)]

func drawLink(_ path: CGPath, _ colors: [CGColor], glow: CGColor) {
    // Glow: a solid stroke with a coloured shadow, then the gradient painted over it.
    ctx.saveGState()
    ctx.setShadow(offset: .zero, blur: 46, color: glow)
    ctx.setLineWidth(stroke)
    ctx.setStrokeColor(colors[1])
    ctx.addPath(path)
    ctx.strokePath()
    ctx.restoreGState()

    ctx.saveGState()
    ctx.setLineWidth(stroke)
    ctx.addPath(path)
    ctx.replacePathWithStrokedPath()
    ctx.clip()
    let box = path.boundingBox.insetBy(dx: -stroke, dy: -stroke)
    ctx.drawLinearGradient(gradient(colors), start: CGPoint(x: box.minX, y: box.maxY),
                           end: CGPoint(x: box.maxX, y: box.minY), options: [])
    // A thin highlight along the outline gives the tube some depth.
    ctx.resetClip()
    ctx.setLineWidth(4)
    ctx.setStrokeColor(rgb(0xFFFFFF, 0.22))
    ctx.addPath(path)
    ctx.strokePath()
    ctx.restoreGState()
}

ctx.saveGState()
ctx.translateBy(x: 540, y: 560)
ctx.rotate(by: -.pi / 4)               // y is flipped, so this tilts the chain up to the right
ctx.scaleBy(x: 0.78, y: 0.78)

drawLink(linkA, colorsA, glow: rgb(0x9B6BFF, 0.75))
drawLink(linkB, colorsB, glow: rgb(0x4FE0C8, 0.7))
// The caps cross twice, above and below the axis. Redraw A over B at the upper crossing only, so the
// links interlock instead of B simply lying on A. The redraw is clipped to B's own stroke, so its
// edges coincide with B's and leave no seam; the dark shadow sells A passing in front.
ctx.saveGState()
ctx.setLineWidth(stroke + 2)
ctx.addPath(linkB)
ctx.replacePathWithStrokedPath()
ctx.clip()
ctx.clip(to: CGRect(x: -1000, y: -1000, width: 2000, height: 1000))   // y < 0: the upper crossing
ctx.saveGState()
ctx.setShadow(offset: .zero, blur: 18, color: rgb(0x000000, 0.85))
ctx.setLineWidth(stroke)
ctx.setStrokeColor(colorsA[1])
ctx.addPath(linkA)
ctx.strokePath()
ctx.restoreGState()
ctx.saveGState()
ctx.setLineWidth(stroke)
ctx.addPath(linkA)
ctx.replacePathWithStrokedPath()
ctx.clip()
let boxA = linkA.boundingBox.insetBy(dx: -stroke, dy: -stroke)
ctx.drawLinearGradient(gradient(colorsA), start: CGPoint(x: boxA.minX, y: boxA.maxY),
                       end: CGPoint(x: boxA.maxX, y: boxA.minY), options: [])
ctx.restoreGState()                    // back to the B ∩ upper-half clip, not an unclipped context
ctx.setLineWidth(4)
ctx.setStrokeColor(rgb(0xFFFFFF, 0.22))
ctx.addPath(linkA)
ctx.strokePath()
ctx.restoreGState()
ctx.restoreGState()

// Bookmark ribbon hanging from the top edge, kept clear of the corner mask.
let ribbon = CGMutablePath()
let rx: CGFloat = 318, rw: CGFloat = 112, rh: CGFloat = 300, notch: CGFloat = 52
ribbon.move(to: CGPoint(x: rx, y: 0))
ribbon.addLine(to: CGPoint(x: rx + rw, y: 0))
ribbon.addLine(to: CGPoint(x: rx + rw, y: rh))
ribbon.addLine(to: CGPoint(x: rx + rw / 2, y: rh - notch))
ribbon.addLine(to: CGPoint(x: rx, y: rh))
ribbon.closeSubpath()
ctx.saveGState()
ctx.setShadow(offset: CGSize(width: 0, height: 10), blur: 30, color: rgb(0x000000, 0.6))
ctx.setFillColor(rgb(0x5FD9C4))
ctx.addPath(ribbon)
ctx.fillPath()
ctx.restoreGState()
ctx.saveGState()
ctx.addPath(ribbon)
ctx.clip()
ctx.drawLinearGradient(gradient([rgb(0x6FF0CF), rgb(0x7FA6F0)]), start: CGPoint(x: rx, y: 0),
                       end: CGPoint(x: rx, y: rh), options: [])
ctx.restoreGState()

let image = ctx.makeImage()!
let url = URL(fileURLWithPath: outPath) as CFURL
let dest = CGImageDestinationCreateWithURL(url, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dest, image, nil)
guard CGImageDestinationFinalize(dest) else { exit(1) }
print("wrote \(outPath) (\(size)x\(size))")
