package com.example.tagger

// =====================================================================
// Tag query (milestone 7, stage 1). Pure logic, no UI, no disk access.
//
// Syntax:  space = AND      friend tree
//          -name = exclude  -family
//          a|b   = OR       friend|family
//          untagged = file has no live tags (-untagged = has at least one)
// "-" is not allowed inside an OR group (a|-b). The parser reports an error
// instead of guessing.
// =====================================================================

const val UNTAGGED = "untagged"

/** One space-separated word of the query. A negated clause always has exactly one term. */
data class QueryClause(val negated: Boolean, val terms: List<String>)

data class ParsedQuery(val clauses: List<QueryClause>, val errors: List<String>) {
    val isEmpty: Boolean get() = clauses.isEmpty()
    val hasErrors: Boolean get() = errors.isNotEmpty()
}

private val SPACES = Regex("\\s+")

fun parseQuery(text: String): ParsedQuery {
    val clauses = ArrayList<QueryClause>()
    val errors = ArrayList<String>()

    for (token in text.split(SPACES)) {
        if (token.isEmpty()) continue

        if (token.startsWith("-")) {
            val rest = token.substring(1)
            when {
                rest.isEmpty() -> errors.add("\"-\" needs a tag name right after it")
                rest.startsWith("-") -> errors.add("\"$token\": only one - is allowed")
                rest.contains('|') -> errors.add("\"$token\": use -a -b instead of -a|b")
                else -> clauses.add(QueryClause(true, listOf(rest)))
            }
        } else {
            val parts = token.split('|')
            when {
                parts.any { it.isEmpty() } ->
                    errors.add("\"$token\": a | needs a tag on both sides")
                parts.any { it.startsWith("-") } ->
                    errors.add("\"$token\": - cannot be used inside a | group")
                else -> clauses.add(QueryClause(false, parts.distinct()))
            }
        }
    }
    return ParsedQuery(clauses, errors)
}


// ---------- Compiling against the current tag list ----------

class CompiledClause(val negated: Boolean, val ids: IntArray, val untagged: Boolean)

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
    /** [ids] = the raw tag ids stored for one file (deleted/unknown ids are ignored). */
    fun matches(ids: List<Int>): Boolean {
        for (c in clauses) {
            var hit = false
            if (c.untagged) hit = ids.none { it in live }
            if (!hit) {
                for (id in c.ids) {
                    if (id in ids) { hit = true; break }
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
        val ids = ArrayList<Int>()
        var untagged = false
        for (name in c.terms) {
            if (name == UNTAGGED) {
                untagged = true
                continue
            }
            val tag = catalog.byName(name)
            if (tag != null) ids.add(tag.id) else unknown.add(name)
        }
        out.add(CompiledClause(c.negated, ids.toIntArray(), untagged))
    }

    val live = catalog.tags.filter { !it.deleted }.map { it.id }.toHashSet()
    return CompiledQuery(out, live, unknown.toList())
}
