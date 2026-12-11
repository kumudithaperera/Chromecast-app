import PDFKit
import Shared
import UIKit

/// Opens PDFs and pictures for printing. The file is copied first, so the original (often in the app's Inbox) can go.
final class Documents: IosDocuments {
    func open(path: String) -> IosDocument? {
        let source = URL(fileURLWithPath: path)
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }

        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("print-\(UUID().uuidString)", isDirectory: true)
        let copy = folder.appendingPathComponent(source.lastPathComponent)
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try FileManager.default.copyItem(at: source, to: copy)
        } catch {
            return nil
        }
        if source.path.contains("/Inbox/") { try? FileManager.default.removeItem(at: source) }

        if let pdf = PDFDocument(url: copy), pdf.pageCount > 0 {
            return PdfSheets(name: source.lastPathComponent, pdf: pdf, folder: folder)
        }
        if let image = UIImage(contentsOfFile: copy.path) {
            return PictureSheet(name: source.lastPathComponent, image: image, folder: folder)
        }
        try? FileManager.default.removeItem(at: folder)
        return nil
    }
}

/// Draws [content] to fill a white sheet as large as fits, whole and centred, turned a quarter if that makes it larger.
private func sheet(width: Int, height: Int, content: CGSize, draw: (CGContext, CGRect) -> Void) -> Data? {
    guard width > 0, height > 0, content.width > 0, content.height > 0 else { return nil }
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    format.opaque = true
    let size = CGSize(width: width, height: height)
    let image = UIGraphicsImageRenderer(size: size, format: format).image { context in
        UIColor.white.setFill()
        context.fill(CGRect(origin: .zero, size: size))
        let cg = context.cgContext
        let turn = (content.width > content.height) != (size.width > size.height)
        let room = turn ? CGSize(width: size.height, height: size.width) : size
        let scale = min(room.width / content.width, room.height / content.height)
        let drawn = CGSize(width: content.width * scale, height: content.height * scale)
        cg.saveGState()
        if turn {
            cg.translateBy(x: size.width, y: 0)
            cg.rotate(by: .pi / 2)
        }
        draw(cg, CGRect(x: (room.width - drawn.width) / 2, y: (room.height - drawn.height) / 2, width: drawn.width, height: drawn.height))
        cg.restoreGState()
    }
    return image.jpegData(compressionQuality: 0.9)
}

private final class PdfSheets: NSObject, IosDocument {
    let name: String
    let pageCount: Int32
    private let pdf: PDFDocument
    private let folder: URL

    init(name: String, pdf: PDFDocument, folder: URL) {
        self.name = name
        self.pdf = pdf
        self.pageCount = Int32(pdf.pageCount)
        self.folder = folder
    }

    func renderPage(index: Int32, widthPx: Int32, heightPx: Int32) -> Data? {
        guard let page = pdf.page(at: Int(index)) else { return nil }
        let box = PDFDisplayBox.cropBox
        let bounds = page.bounds(for: box)
        return sheet(width: Int(widthPx), height: Int(heightPx), content: bounds.size) { cg, rect in
            // PDF pages are drawn upright with the origin at the bottom left.
            cg.translateBy(x: rect.minX, y: rect.maxY)
            cg.scaleBy(x: rect.width / bounds.width, y: -rect.height / bounds.height)
            page.draw(with: box, to: cg)
        }
    }

    func close() {
        try? FileManager.default.removeItem(at: folder)
    }
}

private final class PictureSheet: NSObject, IosDocument {
    let name: String
    let pageCount: Int32 = 1
    private let image: UIImage
    private let folder: URL

    init(name: String, image: UIImage, folder: URL) {
        self.name = name
        self.image = image
        self.folder = folder
    }

    func renderPage(index: Int32, widthPx: Int32, heightPx: Int32) -> Data? {
        // draw(in:) applies the photo's orientation, so a phone-camera shot comes out upright.
        sheet(width: Int(widthPx), height: Int(heightPx), content: image.size) { _, rect in
            image.draw(in: rect)
        }
    }

    func close() {
        try? FileManager.default.removeItem(at: folder)
    }
}
