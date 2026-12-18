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


// ---------- Self-test (temporary; remove with the debug dialog) ----------

fun runQuerySelfTest(): String {
    val catalog = TagCatalog(
        6,
        listOf(
            Tag(1, "friend"), Tag(2, "tree"), Tag(3, "family"),
            Tag(4, "brother"), Tag(5, "old", deleted = true)
        )
    )
    val files = linkedMapOf(
        "a" to listOf(1, 2),
        "b" to listOf(1, 3),
        "c" to listOf(3, 4),
        "d" to emptyList(),
        "e" to listOf(5),        // only a deleted tag, counts as untagged
        "f" to listOf(2, 1, 4)
    )

    val log = StringBuilder()
    var failed = 0

    fun run(q: String): String {
        val compiled = compileQuery(parseQuery(q), catalog)
        return files.filter { compiled.matches(it.value) }.keys.joinToString(",")
    }

    fun check(q: String, expected: String) {
        val got = run(q)
        val ok = got == expected
        if (!ok) failed++
        log.append(if (ok) "PASS  " else "FAIL  ")
            .append("\"").append(q).append("\" -> ").append(got)
        if (!ok) log.append("  (expected ").append(expected).append(")")
        log.append('\n')
    }

    fun checkError(q: String) {
        val ok = parseQuery(q).hasErrors
        if (!ok) failed++
        log.append(if (ok) "PASS  " else "FAIL  ")
            .append("\"").append(q).append("\" -> error expected\n")
    }

    check("", "a,b,c,d,e,f")
    check("friend", "a,b,f")
    check("friend tree", "a,f")
    check("  friend   tree ", "a,f")
    check("-family", "a,d,e,f")
    check("friend|family", "a,b,c,f")
    check("friend|family tree -brother", "a")
    check("untagged", "d,e")
    check("-untagged", "a,b,c,f")
    check("nosuchtag", "")
    check("-nosuchtag", "a,b,c,d,e,f")
    check("old", "")
    check("friend|nosuchtag", "a,b,f")
    check("untagged|tree", "a,d,e,f")

    checkError("a|-b")
    checkError("-")
    checkError("--a")
    checkError("-a|b")
    checkError("a||b")
    checkError("|")

    log.append('\n').append(if (failed == 0) "ALL PASSED" else "$failed PROBLEM(S)")
    return log.toString()
}