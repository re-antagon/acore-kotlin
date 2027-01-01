package org.antagon.acore.feature.godmenu

import java.math.BigDecimal

/** Fast path for single-line price rules. Return null to parse the entire document with SnakeYAML. */
internal object CompactPrices {
    fun parse(text: String): Map<String, Rule>? {
        val rules = LinkedHashMap<String, Rule>(text.length / 64)
        val numbers = HashMap<String, BigDecimal>()
        var lastBody: String? = null
        var lastRule: Rule? = null
        var pos = 0
        var number = 0
        while (pos < text.length) {
            number++
            val start = pos
            var limit = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            pos = limit + 1
            if (limit > start && text[limit - 1] == '\r') limit--
            if (start == limit || text[start] == '#') continue
            val line = text.substring(start, limit)
            if (line[0] <= ' ') {
                val trimmed = line.trimStart()
                if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
                return null
            }
            val split = line.indexOf(": {")
            if (split <= 0) return null
            val body = split + 3
            val end = line.indexOf('}', body)
            if (end < 0) return null
            if (end + 1 < line.length) {
                if (line[end + 1] != ' ') return null
                val suffix = line.substring(end + 1).trimStart()
                if (suffix.isNotEmpty() && !suffix.startsWith('#')) return null
            }
            val id = itemId(line.substring(0, split)) ?: return null
            val rule = if (lastRule != null && lastBody != null &&
                lastBody.length == end - body && line.startsWith(lastBody, body)) {
                lastRule
            } else {
                lastBody = line.substring(body, end)
                lastRule = fields(id, lastBody, numbers) ?: return null
                lastRule
            }
            require(rules.put(id, rule) == null) { "Duplicate item $id on line $number" }
        }
        return rules
    }

    private fun itemId(key: String): String? {
        val id = when {
            key.startsWith("'#") && key.endsWith('\'') ||
                key.startsWith("\"#") && key.endsWith('"') -> key.substring(1, key.lastIndex)
            key.startsWith("minecraft:") || key.startsWith("mythic:") || key.startsWith("nexo:") -> key
            else -> return null
        }
        if (id.any { it !in '!'..'~' || it in "'\"\\{}[],&!" }) return null
        return if (id.startsWith("minecraft:") || id.startsWith('#')) id.lowercase() else id
    }

    private fun fields(id: String, body: String, numbers: MutableMap<String, BigDecimal>): Rule? {
        val rule = Rule()
        var pos = 0
        while (pos < body.length) {
            val colon = body.indexOf(": ", pos)
            if (colon < 0) return null
            val name = body.substring(pos, colon).trim { it <= ' ' }
            if (name.isEmpty() || name[0] !in 'a'..'z') return null
            val end = body.indexOf(',', colon + 2).let { if (it < 0) body.length else it }
            val token = body.substring(colon + 2, end).trim { it <= ' ' }
            val value = numbers[token] ?: run {
                if (token.any { it !in '0'..'9' && it != '-' && it != '.' }) return null
                val parsed = try {
                    BigDecimal(token)
                } catch (_: NumberFormatException) {
                    return null
                }
                if (numbers.size < 512) numbers[token] = parsed
                parsed
            }
            rule.add(id, name, value)
            pos = end + 1
        }
        return rule.finish(id)
    }
}
