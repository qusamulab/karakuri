package io.github.qusamulab.karakuri

import com.google.re2j.Pattern
import java.math.BigDecimal

data class QueryInput(val row: Reading, val changes: Int, val previous: String? = null)

/**
 * Small, bounded query grammar. AND binds more tightly than OR. Quotes protect delimiters.
 * User patterns run on RE2/J, so a regex cannot make the game thread backtrack exponentially.
 */
class FieldQuery(val text: String) {
    private val groups = parse(text.trim())
    fun matches(sample: QueryInput): Boolean =
        groups.any { group -> group.all { it(sample) } }

    private fun parse(input: String): List<List<(QueryInput) -> Boolean>> {
        require(input.length <= 512) { "Query exceeds 512 characters." }
        if (input.isEmpty()) return listOf(emptyList())
        val groups = mutableListOf<MutableList<(QueryInput) -> Boolean>>(mutableListOf())
        var quoted = false
        var start = 0
        var i = 0
        while (i < input.length) {
            if (input[i] == '"') quoted = !quoted
            val separator = if (quoted) null else listOf(" AND ", " OR ").find { input.startsWith(it, i, true) }
            if (separator == null) { i++; continue }
            groups.last().add(predicate(input.substring(start, i).trim()))
            if (separator == " OR ") groups.add(mutableListOf())
            i += separator.length
            start = i
        }
        require(!quoted) { "Missing closing quote." }
        groups.last().add(predicate(input.substring(start).trim()))
        return groups
    }

    private fun predicate(token: String): (QueryInput) -> Boolean {
        require(token.isNotBlank()) { "Missing clause." }
        val parts = operator.matchEntire(token)
        if (parts == null) {
            if (token.equals("changed", true)) return { it.previous != null && it.row.value != it.previous }
            if (token.equals("frozen", true)) return { it.row.frozen }
            if (token.equals("increased", true) || token.equals("decreased", true)) {
                val up = token.equals("increased", true)
                return { it.row.kind.numeric && it.previous != null &&
                    decimal(it.row.value).compareTo(decimal(it.previous)) == (if (up) 1 else -1) }
            }
            if (token.toBigDecimalOrNull() != null) return predicate("value=$token")
            return predicate("name:$token")
        }
        val (key, op, raw) = parts.destructured
        val target = raw.trim().removeSurrounding("\"")
        val field = key.lowercase()
        if (field == "name" && op == "~") {
            val re = try { Pattern.compile(target, Pattern.CASE_INSENSITIVE) }
                catch (e: RuntimeException) { throw IllegalArgumentException("Invalid regex: ${e.message}") }
            return { re.matcher(it.row.name).find() || re.matcher(it.row.id).find() }
        }
        if (field == "value" && op == "~") {
            val values = target.split(":", limit=2)
            require(values.size == 2) { "Use value~120:5 for 120 ± 5." }
            val center = decimal(values[0])
            val tolerance = decimal(values[1])
            require(tolerance.signum() >= 0) { "Tolerance cannot be negative." }
            return { it.row.kind.numeric && (decimal(it.row.value) - center).abs() <= tolerance }
        }
        require(op != "~") { "Use ~ with name or value." }
        val expected = if (field in setOf("changes","value")) runCatching { decimal(target) }.getOrNull() else null
        require(op in setOf(":", "=", "!=") || expected != null) { "A numeric comparison requires a number." }
        return { input ->
            val row = input.row
            val candidates = when (field) {
                "name" -> listOf(row.name, row.id)
                "id" -> listOf(row.id)
                "type" -> listOf(row.kind.name)
                "category" -> listOf(row.category)
                "changes" -> listOf(input.changes.toString())
                else -> listOf(row.value)
            }
            val numeric = expected != null && (field == "changes" || row.kind.numeric)
            val compare = if (numeric) decimal(candidates[0]).compareTo(expected) else 0
            when (op) {
                ":" -> candidates.any { it.contains(target, true) }
                "=", "!=" -> (if (numeric) compare == 0 else candidates.any { it.equals(target, true) }) == (op == "=")
                ">" -> numeric && compare > 0
                ">=" -> numeric && compare >= 0
                "<" -> numeric && compare < 0
                else -> numeric && compare <= 0
            }
        }
    }
    private companion object {
        val operator = Regex("""(name|id|type|category|changes|value)\s*(>=|<=|!=|:|~|>|<|=)(.*)""", RegexOption.IGNORE_CASE)
    }
}
