import Foundation
import Vision
import AppKit

let path = CommandLine.arguments[1]
guard let image = NSImage(contentsOfFile: path),
      let cgImage = image.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
    print("cannot load image")
    exit(1)
}
let request = VNDetectBarcodesRequest()
request.symbologies = [.qr]
let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
try? handler.perform([request])
let results = request.results ?? []
if results.isEmpty {
    print("NO QR FOUND")
    exit(2)
}
for observation in results {
    print(observation.payloadStringValue ?? "nil")
}
