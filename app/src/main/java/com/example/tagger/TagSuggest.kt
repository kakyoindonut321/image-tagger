package com.example.tagger

// =====================================================================
// Suggestions for the filter field (milestone 7, stage 3).
// Pure logic. Works on the word under the cursor, not only the last word.
// =====================================================================

/** A tag name inside the typed text (without a leading - or a | around it). end is exclusive. */
data class TextPart(val start: Int, val end: Int)

/**
 * Finds every tag-name part in the typed text: "friend|fa -tree" -> friend, fa, tree.
 * @key:value searches are not tag names, so they are skipped (quotes are respected).
 */
fun scanParts(text: String): List<TextPart> {
    val out = ArrayList<TextPart>()
    for (t in tokenize(text)) {
        var s = t.start
        if (text[s] == '-') s++
        if (s < t.end && text[s] == '@') continue   // a whole @ search

        var p = s
        while (p <= t.end) {
            if (p == t.end || text[p] == '|') {
                // a part after a | that starts with @ is an error case; not a tag either
                if (p > s && text[s] != '@') out.add(TextPart(s, p))
                s = p + 1
            }
            p++
        }
    }
    return out
}

/** One dropdown row. [count] = files in this folder with the tag (null = not shown). */
data class Suggestion(val name: String, val count: Int?)

/** The suggestions for the word under the cursor, plus which part of the text a pick replaces. */
class SuggestionSet(val start: Int, val end: Int, val items: List<Suggestion>)

/**
 * Suggestions for the word the cursor is in or touches, or null if there is nothing to suggest
 * (cursor not in a word, or nothing typed yet in it).
 * Matching uses the text before the cursor. Tags that start with it come first, then tags that
 * merely contain it; ties go by file count, then name. Tags already used elsewhere in the
 * query are left out.
 */
fun suggestFor(
    text: String,
    cursor: Int,
    catalog: TagCatalog,
    counts: Map<Int, Int>?,   // null = do not show counts
    max: Int
): SuggestionSet? {
    val c = cursor.coerceIn(0, text.length)
    val parts = scanParts(text)
    val cur = parts.firstOrNull { c >= it.start && c <= it.end } ?: return null

    val typed = text.substring(cur.start, c)
    if (typed.isEmpty()) return null

    val used = parts.filter { it !== cur }.map { text.substring(it.start, it.end) }.toHashSet()

    val found = ArrayList<Suggestion>()
    for (t in catalog.active) {
        if (t.deleted || t.name in used) continue
        if (!t.name.contains(typed)) continue
        found.add(Suggestion(t.name, if (counts == null) null else (counts[t.id] ?: 0)))
    }
    if (UNTAGGED !in used && UNTAGGED.contains(typed)) {
        found.add(Suggestion(UNTAGGED, null))
    }

    if (NOTED !in used && NOTED.contains(typed)) {
        found.add(Suggestion(NOTED, null))
    }

    found.sortWith(
        compareBy<Suggestion>(
            { if (it.name.startsWith(typed)) 0 else 1 },
            { -(it.count ?: 0) },
            { it.name }
        )
    )

    if (found.isEmpty()) return null
    return SuggestionSet(cur.start, cur.end, found.take(max))
}

/**
 * Puts the picked name in place of the word being edited.
 * Adds a space after it when the word was at the very end. If a space already follows,
 * the cursor just moves past it. If a | follows (editing inside an OR group), no space is added.
 * Returns the new text and where the cursor goes.
 */
fun applySuggestion(text: String, set: SuggestionSet, name: String): Pair<String, Int> {
    val before = text.substring(0, set.start)
    val after = text.substring(set.end)

    return when {
        after.isEmpty() -> (before + name + " ") to (before.length + name.length + 1)
        after[0].isWhitespace() -> (before + name + after) to (before.length + name.length + 1)
        else -> (before + name + after) to (before.length + name.length)
    }
}