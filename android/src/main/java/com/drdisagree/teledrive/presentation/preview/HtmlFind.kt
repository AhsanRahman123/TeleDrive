package com.drdisagree.teledrive.presentation.preview

/**
 * vc265 — HTML document Find scripts, injected into the frozen
 * HtmlPreview WebView through the Find seam only (load, update,
 * teardown, link routing and selection stay byte-identical).
 *
 * The script mirrors the Kotlin matcher (DocFind.kt) exactly:
 * NFC-normalised copies on both sides (composed কো finds
 * decomposed ক+ে+া), ZWSP/BOM stripped, ZWNJ/ZWJ preserved,
 * hyphen/space/line-break variants folded, Bengali digits folded,
 * case folded, and match ranges always span whole grapheme
 * clusters so a conjunct is never sliced. Text is gathered across
 * element boundaries (a word split by inline markup still
 * matches), skipping script/style/noscript subtrees.
 *
 * Highlighting uses the CSS Custom Highlight API where the
 * WebView supports it (no DOM mutation — page scripts and
 * checklists are untouched); otherwise matches are wrapped in
 * <mark> elements and unwrapped on clear. The current match is
 * scrolled into view either way. The query reaches the script
 * JSON-quoted, never spliced raw.
 */

private const val HTML_FIND_COMMON = """
function __tdFindNormalise(text) {
  var out = '';
  var starts = [];
  var ends = [];
  var i = 0;
  function isSpaceHyphen(ch) {
    return /\s/.test(ch) || ch === '\u00a0' || ch === '-' ||
      (ch >= '\u2010' && ch <= '\u2015') || ch === '\u2212';
  }
  function isMark(ch) {
    return /[\u0300-\u036f\u064b-\u065f\u0670\u0640\u0900-\u097f\u0980-\u09ff]/.test(ch) &&
      /\p{M}/u.test(ch);
  }
  while (i < text.length) {
    var ch = text[i];
    if (ch === '\u200b' || ch === '\ufeff') { i++; continue; }
    if (isSpaceHyphen(ch)) {
      var j = i + 1;
      while (j < text.length && isSpaceHyphen(text[j])) j++;
      out += ' '; starts.push(i); ends.push(j); i = j; continue;
    }
    var k = i + 1;
    while (k < text.length) {
      var next = text[k];
      if (isMark(next) || next === '\u200c' || next === '\u200d') {
        k++;
        if ((next === '\u200c' || next === '\u200d') && k < text.length) k++;
      } else break;
    }
    var cluster = text.substring(i, k).normalize('NFC');
    for (var c = 0; c < cluster.length; c++) {
      var folded = cluster[c];
      if (folded >= '\u09e6' && folded <= '\u09ef') {
        folded = String(folded.charCodeAt(0) - 0x09e6);
      } else {
        folded = folded.toLowerCase();
      }
      out += folded; starts.push(i); ends.push(k);
    }
    i = k;
  }
  return { text: out, starts: starts, ends: ends };
}
function __tdFindClear() {
  if (window.CSS && CSS.highlights) {
    CSS.highlights.delete('td-find');
    CSS.highlights.delete('td-find-current');
  }
  var marks = document.querySelectorAll('mark[data-td-find]');
  for (var i = marks.length - 1; i >= 0; i--) {
    var mark = marks[i];
    var parent = mark.parentNode;
    if (!parent) continue;
    while (mark.firstChild) parent.insertBefore(mark.firstChild, mark);
    parent.removeChild(mark);
    parent.normalize();
  }
  window.__tdFindRanges = [];
  window.__tdFindCurrent = -1;
}
function __tdFindPaint() {
  var ranges = window.__tdFindRanges || [];
  var current = window.__tdFindCurrent;
  if (window.CSS && CSS.highlights && window.Highlight) {
    if (!document.getElementById('td-find-style')) {
      var style = document.createElement('style');
      style.id = 'td-find-style';
      style.textContent =
        '::highlight(td-find){background:rgba(255,213,79,.55);color:inherit}' +
        '::highlight(td-find-current){background:rgba(255,143,0,.85);color:inherit}';
      (document.head || document.documentElement).appendChild(style);
    }
    var others = ranges.filter(function(_, idx) { return idx !== current; });
    if (others.length) CSS.highlights.set('td-find', new Highlight(...others));
    else CSS.highlights.delete('td-find');
    if (current >= 0 && ranges[current]) {
      CSS.highlights.set('td-find-current', new Highlight(ranges[current]));
    } else {
      CSS.highlights.delete('td-find-current');
    }
  }
  if (current >= 0 && ranges[current]) {
    var rect = ranges[current].getBoundingClientRect();
    if (rect && (rect.top < 0 || rect.bottom > window.innerHeight)) {
      window.scrollBy(0, rect.top - window.innerHeight / 3);
    }
  }
}
"""

/**
 * Search [query], highlight every match, reveal the first, and
 * return the match count as a JSON number string.
 */
internal fun htmlFindSearchScript(query: String): String {
    val quoted = htmlFindQuote(query)
    return """
(function() {
$HTML_FIND_COMMON
  __tdFindClear();
  var needle = __tdFindNormalise($quoted).text.replace(/^ +| +$/g, '');
  if (!needle || !document.body) return 0;
  var walker = document.createTreeWalker(
    document.body, NodeFilter.SHOW_TEXT, {
      acceptNode: function(node) {
        var parent = node.parentNode;
        while (parent) {
          var tag = parent.tagName;
          if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' ||
              tag === 'TEXTAREA') return NodeFilter.FILTER_REJECT;
          parent = parent.parentNode;
        }
        return node.nodeValue && node.nodeValue.trim()
          ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT;
      }
    });
  var nodes = [];
  var full = '';
  var node;
  while ((node = walker.nextNode())) {
    nodes.push({ node: node, start: full.length });
    full += node.nodeValue;
    // A separator between text nodes folds to a space, so words
    // in neighbouring elements never fuse into a false match,
    // while a phrase across elements still matches.
    full += '\n';
  }
  var haystack = __tdFindNormalise(full);
  var ranges = [];
  var from = 0;
  while (true) {
    var at = haystack.text.indexOf(needle, from);
    if (at < 0) break;
    var origStart = haystack.starts[at];
    var origEnd = haystack.ends[at + needle.length - 1];
    // Map original offsets back to (node, offset) pairs. The
    // separator newline belongs to no node; clamp inside nodes.
    function locate(offset, isEnd) {
      var lo = 0, hi = nodes.length - 1, found = null;
      while (lo <= hi) {
        var mid = (lo + hi) >> 1;
        var entry = nodes[mid];
        var entryEnd = entry.start + entry.node.nodeValue.length;
        if (offset < entry.start) hi = mid - 1;
        else if (offset > entryEnd || (offset === entryEnd && !isEnd && mid < nodes.length - 1)) lo = mid + 1;
        else { found = entry; break; }
      }
      if (!found) found = offset <= 0 ? nodes[0] : nodes[nodes.length - 1];
      var local = offset - found.start;
      local = Math.max(0, Math.min(local, found.node.nodeValue.length));
      return { node: found.node, offset: local };
    }
    var startAt = locate(origStart, false);
    var endAt = locate(origEnd, true);
    try {
      var range = document.createRange();
      range.setStart(startAt.node, startAt.offset);
      range.setEnd(endAt.node, endAt.offset);
      if (!range.collapsed) ranges.push(range);
    } catch (e) { /* a node changed under us; skip this match */ }
    from = at + needle.length;
  }
  window.__tdFindRanges = ranges;
  window.__tdFindCurrent = ranges.length ? 0 : -1;
  if (!(window.CSS && CSS.highlights && window.Highlight)) {
    // Fallback: wrap each range in a <mark>. Extract + insert
    // keeps cross-element matches wrapped as one mark.
    for (var r = ranges.length - 1; r >= 0; r--) {
      try {
        var mark = document.createElement('mark');
        mark.setAttribute('data-td-find', r === 0 ? 'current' : 'match');
        mark.style.background = r === 0
          ? 'rgba(255,143,0,.85)' : 'rgba(255,213,79,.55)';
        mark.style.color = 'inherit';
        ranges[r].surroundContents(mark);
      } catch (e) {
        try {
          var frag = ranges[r].extractContents();
          var wrap = document.createElement('mark');
          wrap.setAttribute('data-td-find', r === 0 ? 'current' : 'match');
          wrap.style.background = r === 0
            ? 'rgba(255,143,0,.85)' : 'rgba(255,213,79,.55)';
          wrap.style.color = 'inherit';
          wrap.appendChild(frag);
          ranges[r].insertNode(wrap);
        } catch (e2) { /* leave this match unhighlighted */ }
      }
    }
    // Ranges are stale after wrapping; rebuild current reveal
    // from the marks themselves.
    var currentMark = document.querySelector('mark[data-td-find="current"]');
    if (currentMark) {
      var mrect = currentMark.getBoundingClientRect();
      if (mrect.top < 0 || mrect.bottom > window.innerHeight) {
        window.scrollBy(0, mrect.top - window.innerHeight / 3);
      }
    }
    window.__tdFindRanges = [];
    window.__tdFindMarkMode = true;
    return ranges.length;
  }
  window.__tdFindMarkMode = false;
  __tdFindPaint();
  return ranges.length;
})()
""".trimIndent()
}

/** Reveal match [index] (wrap already decided Kotlin-side). */
internal fun htmlFindRevealScript(index: Int): String = """
(function() {
$HTML_FIND_COMMON
  if (window.__tdFindMarkMode) {
    var marks = document.querySelectorAll('mark[data-td-find]');
    if (!marks.length) return -1;
    var at = (($index % marks.length) + marks.length) % marks.length;
    for (var i = 0; i < marks.length; i++) {
      var isCurrent = i === at;
      marks[i].setAttribute('data-td-find', isCurrent ? 'current' : 'match');
      marks[i].style.background = isCurrent
        ? 'rgba(255,143,0,.85)' : 'rgba(255,213,79,.55)';
    }
    var rect = marks[at].getBoundingClientRect();
    if (rect.top < 0 || rect.bottom > window.innerHeight) {
      window.scrollBy(0, rect.top - window.innerHeight / 3);
    }
    return at;
  }
  var ranges = window.__tdFindRanges || [];
  if (!ranges.length) return -1;
  window.__tdFindCurrent = (($index % ranges.length) + ranges.length) % ranges.length;
  __tdFindPaint();
  return window.__tdFindCurrent;
})()
""".trimIndent()

/** Remove every find highlight; the page returns to itself. */
internal fun htmlFindClearScript(): String = """
(function() {
$HTML_FIND_COMMON
  __tdFindClear();
  window.__tdFindMarkMode = false;
  return 0;
})()
""".trimIndent()

/** JSON string quoting for the query (pure; host-testable). */
internal fun htmlFindQuote(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000c' -> out.append("\\f")
            else -> if (ch < ' ') {
                out.append("\\u")
                out.append(ch.code.toString(16).padStart(4, '0'))
            } else {
                out.append(ch)
            }
        }
    }
    out.append('"')
    return out.toString()
}
