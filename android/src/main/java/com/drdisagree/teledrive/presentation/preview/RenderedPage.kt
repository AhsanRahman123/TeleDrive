package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap

internal data class RenderedPage(
    val bitmap: Bitmap,
    val links: List<PdfLink>,
    // vc212: the page's own text segments for the selection overlay,
    // extracted at base-render time (API 35+ only — empty below it,
    // see PdfPageText.kt). Defaulted so tile/other producers that do
    // not extract text stay source-compatible.
    val textSegments: List<PdfTextSegment> = emptyList(),
    // vc221: the page's text as per-char cells for the geometry-true
    // selection layer (see PdfSelectionModel.kt), extracted at the
    // same base-render moment as the segments. PDFium fills these at
    // every API level; the Built-in path fills them on API 35+ only
    // (chunk subdivision), empty below it like the segments.
    val textCells: List<PdfCharCell> = emptyList()
)
