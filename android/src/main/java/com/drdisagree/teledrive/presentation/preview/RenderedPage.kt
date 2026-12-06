package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap

internal data class RenderedPage(
    val bitmap: Bitmap,
    val links: List<PdfLink>,
    // vc212: the page's own text segments for the selection overlay,
    // extracted at base-render time (API 35+ only — empty below it,
    // see PdfPageText.kt). Defaulted so tile/other producers that do
    // not extract text stay source-compatible.
    val textSegments: List<PdfTextSegment> = emptyList()
)
