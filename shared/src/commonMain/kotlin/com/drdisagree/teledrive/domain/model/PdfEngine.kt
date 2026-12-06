package com.drdisagree.teledrive.domain.model

/**
 * vc213: the PDF viewer's rendering engine, chosen by the user in the
 * viewer itself and persisted like the other preview preferences.
 *
 * [BUILTIN] is the framework `PdfRenderer` path — the vc211
 * phone-verified fallback, and the default for every existing install.
 * [PDFIUM] is the bundled PDFium engine (io.legere:pdfiumandroid),
 * which also carries a text layer at every API level.
 */
enum class PdfEngine {
    BUILTIN,
    PDFIUM
}
