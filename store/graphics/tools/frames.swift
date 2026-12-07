// Draws the App Store device frames from the iOS Simulator's own artwork: the vector device chrome in
// /Library/Developer/DeviceKit/Chrome and the screen masks of the simulator device types. Each frame is one
// PNG holding the device body, its buttons and the black glass, with the screen cut out in the shape of the
// real display (rounded corners, camera hole, Dynamic Island). The capture is placed under it.
//
// Usage: xcrun swift tools/frames.swift <output folder>
// Writes <kind>.png per device and frames.js, which tells template.html where the screen and body sit.
// The artwork is Apple's and comes from the local Xcode install, so the output is not kept in the repository.

import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let out = URL(fileURLWithPath: CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "frames")
try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)

let chromeRoot = "/Library/Developer/DeviceKit/Chrome"
let deviceTypes = "/Library/Developer/CoreSimulator/Profiles/DeviceTypes"
let scale: CGFloat = 4          // pixels per point in the frame images
let margin: CGFloat = 8         // points of room around the body for the buttons

func pdf(_ path: String) -> CGPDFPage {
    guard let doc = CGPDFDocument(URL(fileURLWithPath: path) as CFURL), let page = doc.page(at: 1) else {
        fatalError("missing \(path): install Xcode and its iOS Simulator runtime")
    }
    return page
}

func chromePart(_ chrome: String, _ name: String) -> CGPDFPage {
    pdf("\(chromeRoot)/\(chrome).devicechrome/Contents/Resources/\(name).pdf")
}

/// A device type's screen mask (the simulator's framebuffer mask), found by its identifier.
func mask(_ id: String) -> CGPDFPage {
    let e = FileManager.default.enumerator(atPath: deviceTypes)!
    while let p = e.nextObject() as? String {
        if p.hasSuffix("\(id).pdf") { return pdf("\(deviceTypes)/\(p)") }
    }
    fatalError("missing mask \(id)")
}

/// Draws a PDF page stretched into a rect given in top-left point coordinates of the canvas.
func draw(_ page: CGPDFPage, _ r: CGRect, in ctx: CGContext, canvasHeight h: CGFloat) {
    let box = page.getBoxRect(.mediaBox)
    ctx.saveGState()
    // Some slices hold artwork past their box, which a page draw does not clip.
    ctx.clip(to: CGRect(x: r.minX, y: h - r.maxY, width: r.width, height: r.height))
    ctx.translateBy(x: r.minX, y: h - r.maxY)
    ctx.scaleBy(x: r.width / box.width, y: r.height / box.height)
    ctx.translateBy(x: -box.minX, y: -box.minY)
    ctx.drawPDFPage(page)
    ctx.restoreGState()
}

func canvas(_ w: CGFloat, _ h: CGFloat) -> CGContext {
    let ctx = CGContext(data: nil, width: Int((w * scale).rounded()), height: Int((h * scale).rounded()), bitsPerComponent: 8,
                        bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.scaleBy(x: scale, y: scale)
    ctx.interpolationQuality = .high
    return ctx
}

/// Rounded rect path in top-left canvas coordinates.
func rounded(_ r: CGRect, _ radius: CGFloat, canvasHeight h: CGFloat) -> CGPath {
    CGPath(roundedRect: CGRect(x: r.minX, y: h - r.maxY, width: r.width, height: r.height),
           cornerWidth: radius, cornerHeight: radius, transform: nil)
}

struct Button {               // rect in body coordinates (points); `turned` draws the artwork a quarter turn
    let image: CGPDFPage; let rect: CGRect; var turned = false
}

struct Frame {
    var size: CGSize        // body
    var screen: CGRect      // in body coordinates
    var body: (CGContext, CGFloat) -> Void   // draws the body at the origin of a canvas of the given height
    var buttons: [Button]
    var screenMask: CGPDFPage
    var cutouts: [(CGRect, CGFloat)]   // camera holes and islands, in screen coordinates, with their corner radius
}

/// The whole frame, upright: buttons under the body, the body, then the screen cut out of it.
func render(_ f: Frame) -> CGImage {
    let w = f.size.width + 2 * margin, h = f.size.height + 2 * margin
    let ctx = canvas(w, h)
    for b in f.buttons {
        let r = b.rect.offsetBy(dx: margin, dy: margin)
        if !b.turned { draw(b.image, r, in: ctx, canvasHeight: h); continue }
        // Draw it upright in a rect of swapped sides, turned about the rect's centre.
        ctx.saveGState()
        ctx.translateBy(x: r.midX, y: h - r.midY)
        ctx.rotate(by: .pi / 2)
        ctx.translateBy(x: -r.midX, y: -(h - r.midY))
        draw(b.image, CGRect(x: r.midX - r.height / 2, y: r.midY - r.width / 2, width: r.height, height: r.width), in: ctx, canvasHeight: h)
        ctx.restoreGState()
    }
    ctx.saveGState()
    ctx.translateBy(x: margin, y: -margin)
    f.body(ctx, h)
    ctx.restoreGState()
    let screen = f.screen.offsetBy(dx: margin, dy: margin)
    ctx.setBlendMode(.destinationOut)
    draw(f.screenMask, screen, in: ctx, canvasHeight: h)
    ctx.setBlendMode(.normal)
    ctx.setFillColor(CGColor(red: 0, green: 0, blue: 0, alpha: 1))
    for (r, radius) in f.cutouts {
        ctx.addPath(rounded(r.offsetBy(dx: screen.minX, dy: screen.minY), radius, canvasHeight: h))
        ctx.fillPath()
    }
    return ctx.makeImage()!
}

/// A quarter turn counter-clockwise, as the Duo's outer display is turned for landscape.
func turnLeft(_ image: CGImage) -> CGImage {
    let ctx = CGContext(data: nil, width: image.height, height: image.width, bitsPerComponent: 8, bytesPerRow: 0,
                        space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.translateBy(x: CGFloat(image.height), y: 0)
    ctx.rotate(by: .pi / 2)
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
    return ctx.makeImage()!
}

func save(_ image: CGImage, _ name: String) {
    let dest = CGImageDestinationCreateWithURL(out.appendingPathComponent("\(name).png") as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, image, nil)
    CGImageDestinationFinalize(dest)
}

var geometry: [String: Any] = [:]
/// `corners` (top left, top right, bottom right, bottom left, in points) round the capture under the frame so its
/// corners stay inside the body: a little tighter than the display's own, whose shape the frame's cut-out gives.
func record(_ kind: String, body: CGSize, screen: CGRect, corners: [CGFloat]) {
    let canvas = CGSize(width: body.width + 2 * margin, height: body.height + 2 * margin)
    func r(_ x: CGRect) -> [String: CGFloat] { ["x": x.minX, "y": x.minY, "w": x.width, "h": x.height] }
    geometry[kind] = ["canvas": ["w": canvas.width, "h": canvas.height],
                      "body": r(CGRect(x: margin, y: margin, width: body.width, height: body.height)),
                      "screen": r(screen.offsetBy(dx: margin, dy: margin)), "corners": corners]
}

// Buttons stick out of the body by this much, as the Simulator draws them.
let reach: CGFloat = 4

// iPhone 17 (phone11): a 402 × 874 pt screen in a 436 × 908 pt body.
do {
    let c = "phone11", size = CGSize(width: 436, height: 908)
    let screen = CGRect(x: 17, y: 17, width: 402, height: 874)
    let vol = chromePart(c, "Vol BTN"), mute = chromePart(c, "Mute BTN"), power = chromePart(c, "X_Power BTN")
    func left(_ p: CGPDFPage, _ y: CGFloat) -> Button {
        let b = p.getBoxRect(.mediaBox); return Button(image: p, rect: CGRect(x: -reach, y: y, width: b.width, height: b.height))
    }
    let pb = power.getBoxRect(.mediaBox)
    let f = Frame(size: size, screen: screen,
                  body: { ctx, h in draw(chromePart(c, "PhoneComposite"), CGRect(origin: .zero, size: size), in: ctx, canvasHeight: h) },
                  buttons: [left(mute, 160), left(vol, 221), left(vol, 300),
                            Button(image: power, rect: CGRect(x: size.width + reach - pb.width, y: 262, width: pb.width, height: pb.height))],
                  screenMask: mask("4E5532ED-1470-47D1-BDF4-7AA90C26957A"),
                  // The Dynamic Island, centred 11.3 pt below the top edge.
                  cutouts: [(CGRect(x: (402 - 125) / 2, y: 11.3, width: 125, height: 36.7), 18.35)])
    save(render(f), "iphone")
    record("iphone", body: size, screen: screen, corners: [49, 49, 49, 49])
}

// iPad Pro 13-inch (tablet5): no composite, so the body is built from its nine slices around a 1032 × 1376 pt screen.
do {
    let c = "tablet5", bezel: CGFloat = 46
    let screen = CGRect(x: bezel, y: bezel, width: 1032, height: 1376)
    let size = CGSize(width: screen.width + 2 * bezel, height: screen.height + 2 * bezel)
    let corner: CGFloat = 96
    let vol = chromePart(c, "VolBTN"), power = chromePart(c, "iPadPowerBTN")
    let vb = vol.getBoxRect(.mediaBox), pb = power.getBoxRect(.mediaBox)
    let f = Frame(size: size, screen: screen,
                  body: { ctx, h in
                      let W = size.width, H = size.height
                      draw(chromePart(c, "iPadTL"), CGRect(x: 0, y: 0, width: corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadTR"), CGRect(x: W - corner, y: 0, width: corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadBL"), CGRect(x: 0, y: H - corner, width: corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadBR"), CGRect(x: W - corner, y: H - corner, width: corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadTop"), CGRect(x: corner, y: 0, width: W - 2 * corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadBase"), CGRect(x: corner, y: H - corner, width: W - 2 * corner, height: corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadLeft"), CGRect(x: 0, y: corner, width: corner, height: H - 2 * corner), in: ctx, canvasHeight: h)
                      draw(chromePart(c, "iPadRight"), CGRect(x: W - corner, y: corner, width: corner, height: H - 2 * corner), in: ctx, canvasHeight: h)
                      // The slices leave the middle open: fill it with the glass.
                      ctx.setFillColor(CGColor(red: 0, green: 0, blue: 0, alpha: 1))
                      ctx.fill(CGRect(x: corner - 1, y: h - (H - corner + 1), width: W - 2 * corner + 2, height: H - 2 * corner + 2))
                  },
                  buttons: [Button(image: vol, rect: CGRect(x: size.width + reach - vb.width, y: 100, width: vb.width, height: vb.height)),
                            Button(image: vol, rect: CGRect(x: size.width + reach - vb.width, y: 163, width: vb.width, height: vb.height)),
                            Button(image: power, rect: CGRect(x: size.width - 74 - pb.width, y: -reach, width: pb.width, height: pb.height))],
                  screenMask: mask("75FF89F9-07DA-41E1-B66E-9AC4AF726865"),
                  cutouts: [])
    save(render(f), "ipad")
    record("ipad", body: size, screen: screen, corners: [14, 14, 14, 14])
}

// iPhone Duo, folded (phone15): drawn upright, hinge on the left, then turned to landscape as its outer display
// is used. The camera hole sits at the top left of the landscape screen.
do {
    // The artwork is 514 pt wide, but its last 9 pt on the right are empty: the body ends at 505.
    let c = "phone15", art = CGSize(width: 514, height: 706), size = CGSize(width: 505, height: 706)
    let screen = CGRect(x: 26, y: 14, width: 466, height: 678)
    let vol = chromePart(c, "Vol BTN"), power = chromePart(c, "X_Power BTN")
    let vb = vol.getBoxRect(.mediaBox), pb = power.getBoxRect(.mediaBox)
    // Upright, the camera is at the top right: 47.7 pt from the top and from the right edge, 37 pt across.
    let cam = CGRect(x: screen.width - 47.7 - 18.5, y: 47.7 - 18.5, width: 37, height: 37)
    let f = Frame(size: size, screen: screen,
                  body: { ctx, h in draw(chromePart(c, "PhoneComposite"), CGRect(origin: .zero, size: art), in: ctx, canvasHeight: h) },
                  buttons: [Button(image: vol, rect: CGRect(x: 236, y: -reach, width: vb.width, height: vb.height)),
                            Button(image: vol, rect: CGRect(x: 316, y: -reach, width: vb.width, height: vb.height)),
                            Button(image: power, rect: CGRect(x: size.width + reach - pb.width, y: 202, width: pb.width, height: pb.height))],
                  screenMask: mask("1C896A2B-F0D7-405C-8D0F-66E4B80AD044"),
                  cutouts: [(cam, 18.5)])
    save(turnLeft(render(f)), "duoouter")
    // Turned left, the upright (x, y) lands at (y, width - x).
    let land = CGRect(x: screen.minY, y: size.width - screen.maxX, width: screen.height, height: screen.width)
    record("duoouter", body: CGSize(width: size.height, height: size.width), screen: land, corners: [42, 42, 2, 2])
}

// iPhone Duo, open: the simulator has no artwork for it, so its body is drawn in the folded chrome's materials
// (a light rim, a graphite band, black glass) around the inner display, two folded halves stacked at the hinge.
do {
    let screen = CGRect(x: 14, y: 14, width: 669, height: 951)
    let size = CGSize(width: screen.width + 28, height: screen.height + 28)
    let radius: CGFloat = 57 + 14
    let c = "phone15"
    let vol = chromePart(c, "Vol BTN"), power = chromePart(c, "X_Power BTN")
    let vb = vol.getBoxRect(.mediaBox), pb = power.getBoxRect(.mediaBox)
    let hinge = size.height / 2
    let f = Frame(size: size, screen: screen,
                  body: { ctx, h in
                      func ring(_ inset: CGFloat, _ grey: CGFloat) {
                          ctx.setFillColor(CGColor(red: grey, green: grey, blue: grey, alpha: 1))
                          ctx.addPath(rounded(CGRect(origin: .zero, size: size).insetBy(dx: inset, dy: inset), radius - inset, canvasHeight: h))
                          ctx.fillPath()
                      }
                      ring(0.5, 126 / 255)   // rim
                      ring(1.2, 44 / 255)    // band
                      ring(6, 0)             // glass
                      // The hinge: a seam across the band on both sides.
                      ctx.setFillColor(CGColor(red: 0.08, green: 0.08, blue: 0.08, alpha: 1))
                      ctx.fill(CGRect(x: 0, y: h - hinge - 1, width: 6, height: 2))
                      ctx.fill(CGRect(x: size.width - 6, y: h - hinge - 1, width: 6, height: 2))
                  },
                  // The buttons of the half that carries the outer display, upper when open: its edge away from the
                  // hinge (the power button, folded on the right) is now the top, and its folded top edge (the
                  // volume buttons, 236 to 382 pt from the hinge) is now the right side above the hinge.
                  buttons: [Button(image: power, rect: CGRect(x: size.width - 315, y: -reach, width: pb.height, height: pb.width), turned: true),
                            Button(image: vol, rect: CGRect(x: size.width + reach - vb.height, y: hinge - 302, width: vb.height, height: vb.width), turned: true),
                            Button(image: vol, rect: CGRect(x: size.width + reach - vb.height, y: hinge - 382, width: vb.height, height: vb.width), turned: true)],
                  screenMask: mask("BF0DC480-5EE2-4EC1-B02B-C75E94759832"),
                  cutouts: [])
    save(render(f), "duoinner")
    record("duoinner", body: size, screen: screen, corners: [40, 40, 40, 40])
}

let json = try JSONSerialization.data(withJSONObject: geometry, options: [.prettyPrinted, .sortedKeys])
try ("// Written by tools/frames.swift: where the body and the screen sit in each frame image, in points.\nwindow.FRAMES = "
     + String(data: json, encoding: .utf8)! + ";\n").write(to: out.appendingPathComponent("frames.js"), atomically: true, encoding: .utf8)
print("frames written to \(out.path)")
