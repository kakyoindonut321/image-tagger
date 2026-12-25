package com.example.tagger

// =====================================================================
// Tag query. Pure logic, no UI, no disk access.
//
// Syntax:  space = AND      friend tree
//          -name = exclude  -family
//          a|b   = OR       friend|family
//          untagged = file has no live tags (-untagged = has at least one)
//          @key:value       a search on the file itself, e.g. @name:"IMG_2026_"
//                           (quotes only needed when the value has spaces)
//          -@key:value      the opposite
// "-" is not allowed inside an OR group (a|-b), and neither is "@".
// The parser reports an error instead of guessing.
// =====================================================================

const val UNTAGGED = "untagged"


// ---------- Search fields: @key:value ----------

/**
 * One kind of @key:value search. [test] gets the typed value and the file and says
 * whether the file matches. To add a new field, add one line to QUERY_FIELDS below.
 */
class QueryField(val key: String, val test: (value: String, file: Entry) -> Boolean)

val QUERY_FIELDS: Map<String, QueryField> = listOf(
    QueryField("name") { value, file -> file.name.contains(value, ignoreCase = true) }
).associateBy { it.key }


// ---------- Tokens ----------

/** A word of the typed text. end is exclusive. Spaces inside "quotes" do not split a word. */
data class QueryToken(val start: Int, val end: Int)

fun tokenize(text: String): List<QueryToken> {
    val out = ArrayList<QueryToken>()
    val n = text.length
    var i = 0
    while (i < n) {
        if (text[i].isWhitespace()) {
            i++
            continue
        }
        val start = i
        var inQuote = false
        while (i < n && (inQuote || !text[i].isWhitespace())) {
            if (text[i] == '"') inQuote = !inQuote
            i++
        }
        out.add(QueryToken(start, i))
    }
    return out
}


// ---------- Parsing ----------

/**
 * One word of the query. A negated clause always has exactly one term.
 * [field] = null for tags; for an @key:value search it is the key and [terms] holds the value.
 */
data class QueryClause(
    val negated: Boolean,
    val terms: List<String>,
    val field: String? = null
)

data class ParsedQuery(val clauses: List<QueryClause>, val errors: List<String>) {
    val isEmpty: Boolean get() = clauses.isEmpty()
    val hasErrors: Boolean get() = errors.isNotEmpty()
}

fun parseQuery(text: String): ParsedQuery {
    val clauses = ArrayList<QueryClause>()
    val errors = ArrayList<String>()

    for (t in tokenize(text)) {
        val token = text.substring(t.start, t.end)

        if (token.startsWith("-")) {
            val rest = token.substring(1)
            when {
                rest.isEmpty() -> errors.add("\"-\" needs a tag name right after it")
                rest.startsWith("-") -> errors.add("\"$token\": only one - is allowed")
                rest.startsWith("@") -> parseFieldTerm(token, rest, true, clauses, errors)
                rest.contains('|') -> errors.add("\"$token\": use -a -b instead of -a|b")
                rest.contains('@') -> errors.add("\"$token\": @ searches stand on their own")
                else -> clauses.add(QueryClause(true, listOf(rest)))
            }
        } else if (token.startsWith("@")) {
            parseFieldTerm(token, token, false, clauses, errors)
        } else {
            val parts = token.split('|')
            when {
                parts.any { it.isEmpty() } ->
                    errors.add("\"$token\": a | needs a tag on both sides")
                parts.any { it.startsWith("-") } ->
                    errors.add("\"$token\": - cannot be used inside a | group")
                token.contains('@') ->
                    errors.add("\"$token\": @ searches cannot be used inside a | group")
                else -> clauses.add(QueryClause(false, parts.distinct()))
            }
        }
    }
    return ParsedQuery(clauses, errors)
}

/** Parses "@key:value" or "@key:\"some value\"". [term] starts with @ (a leading - is already cut). */
private fun parseFieldTerm(
    token: String,
    term: String,
    negated: Boolean,
    clauses: MutableList<QueryClause>,
    errors: MutableList<String>
) {
    val colon = term.indexOf(':')
    if (colon < 0) {
        errors.add("\"$token\": write it like @name:text")
        return
    }

    val key = term.substring(1, colon)
    if (key !in QUERY_FIELDS) {
        val known = QUERY_FIELDS.keys.joinToString(", ") { "@$it:" }
        errors.add("\"@$key\" is not a search. Available: $known")
        return
    }

    val raw = term.substring(colon + 1)
    val value: String

    if (raw.startsWith("\"")) {
        val quotes = raw.count { it == '"' }
        if (quotes % 2 == 1) {
            errors.add("\"$token\": the quote is not closed")
            return
        }
        if (quotes != 2 || !raw.endsWith("\"")) {
            errors.add("\"$token\": the closing quote must be at the end")
            return
        }
        value = raw.substring(1, raw.length - 1)
    } else {
        if (raw.contains('"')) {
            errors.add("\"$token\": a quote must come right after the colon")
            return
        }
        if (raw.contains('|')) {
            errors.add("\"$token\": | cannot be used with @ searches")
            return
        }
        value = raw
    }

    if (value.isEmpty()) {
        errors.add("\"$token\": type some text after the colon")
        return
    }

    clauses.add(QueryClause(negated, listOf(value), key))
}


// ---------- Compiling against the current tag list ----------

class CompiledClause(
    val negated: Boolean,
    val ids: IntArray,
    val untagged: Boolean,
    val field: QueryField? = null,   // set for an @key:value search
    val value: String = ""
)

/**
 * A query with tag names turned into ids. Build it once per (query, tag list),
 * then call matches() for every file.
 * Names that are not live tags are "unknown": a required unknown tag matches
 * nothing, an excluded unknown tag excludes nothing.
 */
class CompiledQuery(
    val clauses: List<CompiledClause>,
    val live: Set<Int>,
    val unknownNames: List<String>
) {
    /** True when the query asks about notes, so callers must add NOTED_ID to noted files. */
    val usesNotes: Boolean = clauses.any { NOTED_ID in it.ids }

    /**
     * [ids] = the raw tag ids stored for one file (deleted/unknown ids are ignored).
     * [file] = the file itself, for @key:value searches.
     */
    fun matches(ids: List<Int>, file: Entry): Boolean {
        for (c in clauses) {
            var hit = false
            if (c.field != null) {
                hit = c.field.test(c.value, file)
            } else {
                if (c.untagged) hit = ids.none { it in live }
                if (!hit) {
                    for (id in c.ids) {
                        if (id in ids) { hit = true; break }
                    }
                }
            }
            // positive clause needs a hit, negated clause needs no hit
            if (hit == c.negated) return false
        }
        return true
    }
}

fun compileQuery(parsed: ParsedQuery, catalog: TagCatalog): CompiledQuery {
    val unknown = LinkedHashSet<String>()
    val out = ArrayList<CompiledClause>()

    for (c in parsed.clauses) {
        if (c.field != null) {
            val f = QUERY_FIELDS[c.field]
            if (f != null) out.add(CompiledClause(c.negated, IntArray(0), false, f, c.terms[0]))
            continue
        }

        val ids = ArrayList<Int>()
        var untagged = false
        for (name in c.terms) {
            if (name == UNTAGGED) {
                untagged = true
                continue
            }
            if (name == NOTED) {
                ids.add(NOTED_ID)
                continue
            }
            val tag = catalog.byName(name)
            if (tag != null) ids.add(tag.id) else unknown.add(name)
        }
        out.add(CompiledClause(c.negated, ids.toIntArray(), untagged))
    }

    // Includes the color tags. NOTED_ID is not in here, so a note alone is still "untagged".
    val live = catalog.active.map { it.id }.toHashSet()
    return CompiledQuery(out, live, unknown.toList())
}