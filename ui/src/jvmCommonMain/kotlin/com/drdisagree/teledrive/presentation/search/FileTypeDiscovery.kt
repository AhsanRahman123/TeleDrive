package com.drdisagree.teledrive.presentation.search

import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.components.fileTypeLabel

/**
 * vc205 (report 84 note 2): the file-type discovery list for the
 * Documents / Archives sections.
 *
 * Pranto's requirement, in his words: search exists and works, but it
 * only helps when he already knows a type's name. He may not know how
 * many kinds of files a section holds — there could be hundreds — and
 * any NEW type he adds later must work automatically. So this list is
 * GENERATED from the files actually present in the section: every
 * distinct type label among them, with its count. There is no
 * hardcoded extension list anywhere in the feature: a type appears
 * here the moment a file of that type exists, and disappears when
 * none remain.
 *
 * The type identity is [fileTypeLabel] — the exact label the app
 * already prints on every file's placeholder ("pdf", "txt", "7z",
 * ...): the name's extension when there is one, else the MIME
 * subtype, else the category word. Filtering by the same label keeps
 * one promise: the type a file SHOWS is the type it is FOUND under.
 */

/** One row of the discovery list: a type [label] and how many files carry it. */
data class FileTypeCount(val label: String, val count: Int)

/** The distinct types among [files], most numerous first, ties alphabetical. */
fun fileTypeCounts(files: List<DriveFile>): List<FileTypeCount> =
    files.groupingBy { fileTypeLabel(it.name, it.mimeType, it.category) }
        .eachCount()
        .map { (label, count) -> FileTypeCount(label, count) }
        .sortedWith(compareByDescending<FileTypeCount> { it.count }.thenBy { it.label })

/** True when [file]'s shown type label is [label] (the filter's one rule). */
fun fileMatchesType(file: DriveFile, label: String): Boolean =
    fileTypeLabel(file.name, file.mimeType, file.category) == label
