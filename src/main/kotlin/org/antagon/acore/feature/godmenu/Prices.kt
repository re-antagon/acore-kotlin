package org.antagon.acore.feature.godmenu

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.Tag
import java.io.Reader
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

internal val gods: Set<String> = java.util.Set.of("infinitum", "mater", "fungus", "finis", "bellum", "cosm", "distorta", "ignos")

private val godIndex = HashMap<String, Int>().apply { for (god in gods) put(god, size) }

internal class PriceCache {
    private var source: String? = null
    private var table: Prices? = null

    fun load(path: Path, expand: (String) -> List<String>): Prices {
        val text = Files.readString(path)
        if (text == source) return checkNotNull(table)
        val compiled = Prices(text, expand)
        source = text
        table = compiled
        return compiled
    }

    fun invalidate() {
        source = null
        table = null
    }
}

internal class Prices(text: String, expand: (String) -> List<String> = { listOf(it) }) {
    constructor(input: Reader, expand: (String) -> List<String> = { listOf(it) }) :
        this(input.use { it.readText() }, expand)

    private val rates: Map<String, Array<BigDecimal?>>
    val size: Int

    init {
        val rules = CompactPrices.parse(text) ?: yamlRules(text)
        size = rules.size
        val table = HashMap<String, Array<BigDecimal?>>(size * 4 / 3 + 1)
        if (rules.keys.none { (it.isNotEmpty() && it[0] == '#') || it == "minecraft:*" }) {
            // Exact IDs cannot compete. Identical immutable rows share their resolved prices.
            for ((id, rule) in rules) {
                val ids = expand(id)
                if (ids.size == 1) table[ids[0]] = rule.resolved
                else for (key in ids) table[key] = rule.resolved
            }
        } else {
            // Compare only rules that actually overlap. Equal ranks keep the first entry.
            val ranks = HashMap<String, LongArray>()
            for ((id, rule) in rules) {
                val kind = when {
                    id == "minecraft:*" -> 0
                    id.startsWith('#') -> 1
                    else -> 2
                }
                val rank = rule.priority.toLong() * 6 + kind * 2
                for (key in expand(id)) {
                    val best = ranks.getOrPut(key) { LongArray(gods.size) { Long.MIN_VALUE } }
                    val prices = table.getOrPut(key) { arrayOfNulls(gods.size) }
                    for (i in prices.indices) {
                        val value = rule.resolved[i] ?: continue
                        val score = rank + if (rule.specific[i] != null) 1 else 0
                        if (score > best[i]) {
                            prices[i] = value
                            best[i] = score
                        }
                    }
                }
            }
        }
        rates = table
    }

    fun price(god: String, id: String): BigDecimal =
        rates[id]?.get(godIndex.getValue(god)) ?: BigDecimal.ZERO
}

internal class Rule {
    val specific = arrayOfNulls<BigDecimal>(gods.size)
    private var common: BigDecimal? = null
    private var order: Int? = null
    val priority get() = order ?: 0
    lateinit var resolved: Array<BigDecimal?>
        private set

    fun add(item: String, field: String, value: BigDecimal) {
        require(value.scale() in -32..32 && value.precision() <= 32) { "Price out of range for $item / $field" }
        when (field) {
            "priority" -> {
                require(order == null) { "Duplicate priority for $item" }
                order = value.intValueExact()
            }
            "all" -> {
                require(common == null) { "Duplicate all for $item" }
                common = value
            }
            else -> {
                val i = godIndex[field] ?: error("Unknown god $field for $item")
                require(specific[i] == null) { "Duplicate $field for $item" }
                specific[i] = value
            }
        }
    }

    fun finish(item: String): Rule {
        require(common != null || specific.any { it != null }) { "Missing prices for $item" }
        resolved = if (common == null) specific else Array(gods.size) { specific[it] ?: common }
        return this
    }
}

private fun normalize(id: String) =
    if (id.startsWith("minecraft:", true) || id.startsWith('#')) id.lowercase() else id

private fun yamlRules(text: String): Map<String, Rule> {
    fun Node.entries() = (this as? MappingNode)?.value
        ?: error("Expected a mapping on line ${startMark.line + 1}")
    fun Node.name() = (this as? ScalarNode)?.value
        ?: error("Expected a key on line ${startMark.line + 1}")

    val options = LoaderOptions().apply { maxAliasesForCollections = 0 }
    val root = Yaml(options).compose(text.reader()) ?: return emptyMap()
    val rules = LinkedHashMap<String, Rule>()
    for (row in root.entries()) {
        val item = normalize(row.keyNode.name())
        val rule = Rule()
        for (field in row.valueNode.entries()) {
            val god = field.keyNode.name()
            val node = field.valueNode
            require(node is ScalarNode && (node.tag == Tag.INT || node.tag == Tag.FLOAT)) {
                "Expected number for $item / $god on line ${node.startMark.line + 1}"
            }
            rule.add(item, god, node.value.toBigDecimalOrNull() ?: error("Invalid price for $item / $god"))
        }
        require(rules.put(item, rule.finish(item)) == null) { "Duplicate item $item on line ${row.keyNode.startMark.line + 1}" }
    }
    return rules
}

internal fun BigDecimal.display() = stripTrailingZeros().toPlainString()
internal fun BigDecimal.signed() = (if (signum() > 0) "+" else "") + display()

internal data class Offer(val id: String, val quantity: Int, val price: BigDecimal, val known: Boolean) {
    val total = price * quantity.toBigDecimal()
}

internal class Quote(offers: Collection<Offer>) {
    val allowed = offers.isNotEmpty()
    val reward = offers.sumOf { it.total }
    val label = when {
        offers.all { it.known } -> reward.display()
        offers.none { it.known } -> "?"
        else -> offers.filter { it.known }.sumOf { it.total }.display() + " + ?"
    }
}
