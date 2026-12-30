package org.antagon.acore.feature.godmenu

import kotlin.test.*

class PricesTest {
    private val prices = Prices("""{
        "minecraft:*": {"all":1},
        "#minecraft:logs": {"all":10,"mater":5},
        "minecraft:BIRCH_LOG": {"all":4,"mater":2},
        "minecraft:oak_log": {"all":4,"ignos":0},
        "mythic:Gem": {"ignos":10},
        "nexo:gem": {"ignos":9}
    }""".reader()) { id ->
        val logs = listOf("minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log")
        when (id) {
            "#minecraft:logs" -> logs
            "minecraft:*" -> logs + "minecraft:stick"
            else -> listOf(id)
        }
    }

    @Test fun vanilla() {
        assertEquals("2", prices.price("mater", "minecraft:birch_log").display())
        assertEquals("4", prices.price("ignos", "minecraft:birch_log").display())
        assertEquals("0", prices.price("ignos", "minecraft:oak_log").display())
        assertEquals("5", prices.price("mater", "minecraft:spruce_log").display())
        assertEquals("10", prices.price("ignos", "minecraft:spruce_log").display())
        gods.forEach { assertEquals("1", prices.price(it, "minecraft:stick").display()) }
    }

    @Test fun priorityAndOverlappingTags() {
        assertEquals("4", prices.price("mater", "minecraft:oak_log").display())
        var expansions = 0
        val compiled = Prices("""{
            "minecraft:birch_log":{"all":4,"mater":2},
            "#minecraft:logs":{"priority":10,"all":10,"mater":5},
            "#minecraft:birch_logs":{"priority":10,"mater":9,"ignos":0}
        }""".reader()) { expansions++; listOf("minecraft:birch_log") }
        repeat(100) {
            assertEquals("5", compiled.price("mater", "minecraft:birch_log").display())
            assertEquals("0", compiled.price("ignos", "minecraft:birch_log").display())
            assertEquals("10", compiled.price("cosm", "minecraft:birch_log").display())
        }
        assertEquals(3, expansions)
    }

    @Test fun custom() {
        assertEquals("10", prices.price("ignos", "mythic:Gem").display())
        assertEquals("9", prices.price("ignos", "nexo:gem").display())
        assertEquals("0", prices.price("mater", "mythic:Gem").display())
        assertEquals("0", prices.price("ignos", "mythic:gem").display())
    }

    @Test fun discovery() {
        val known = Offer("a", 2, "0.025".toBigDecimal(), true)
        val hidden = Offer("b", 64, "-0.05".toBigDecimal(), false)
        val quote = Quote(listOf(known, hidden))
        assertEquals("0.05 + ?", quote.label)
        assertEquals("-3.15", quote.reward.display())
        assertTrue(quote.allowed)
        assertEquals("?", Quote(listOf(hidden)).label)
        assertEquals("-3.2", Quote(listOf(hidden.copy(known = true))).label)
        assertFalse(Quote(emptyList()).allowed)
        val zero = hidden.copy(price = 0.toBigDecimal())
        assertTrue(Quote(listOf(zero)).allowed)
        assertEquals("?", Quote(listOf(zero)).label)
        assertEquals("0", Quote(listOf(zero.copy(known = true))).label)
    }

    @Test fun yamlSections() {
        val yaml = """
            # Брёвна
            '#minecraft:logs': {all: 4, mater: 2} # цена за штуку
            minecraft:BIRCH_LOG:
              priority: 2
              mater: -0.1234567890123456789
        """.trimIndent()
        val p = Prices(yaml.reader()) { listOf("minecraft:birch_log") }
        assertEquals("-0.1234567890123456789", p.price("mater", "minecraft:birch_log").display())
        assertEquals("4", p.price("cosm", "minecraft:birch_log").display())
        assertEquals(0, Prices("# Без цен".reader()).size)
    }

    @Test fun compactMatchesFullYaml() {
        val yaml = """
            # Комментарий
            minecraft:*: {all: 1}
            '#minecraft:logs': {mater: 0, priority: 1, all: -0.02}
            "#minecraft:oak_logs": {priority: 1, mater: 7, ignos: 0.000000000000000001}
            minecraft:OAK_LOG: {mater: 2, all: 4} # строка
            mythic:Gem: {mater: 2, all: 4}
        """.trimIndent()
        val expand = { id: String -> listOf(if (id.startsWith('#') || id == "minecraft:*") "minecraft:oak_log" else id) }
        val fast = Prices(yaml.reader(), expand)
        val full = Prices(("---\n" + yaml).reader(), expand)
        assertEquals(5, fast.size)
        for (god in gods) for (id in listOf("minecraft:oak_log", "mythic:Gem")) {
            assertEquals(full.price(god, id), fast.price(god, id))
        }
        assertEquals("0", fast.price("mater", "minecraft:oak_log").display())
        assertEquals("2", fast.price("mater", "mythic:Gem").display())
    }

    @Test fun compactValidation() {
        for (input in listOf(
            "minecraft:a: {all: 1}\nminecraft:A: {all: 2}",
            "mythic:Gem: {all: 2, all: 3}",
            "nexo:gem: {all: 1, priority: 1.5}",
            "nexo:gem: {unknown: 1}",
            "nexo:gem: {all: 0} garbage"
        )) assertFails { Prices(input.reader()) }
    }

    @Test fun reloadCache() {
        val path = java.nio.file.Files.createTempFile("god-prices", ".yml")
        val cache = PriceCache()
        var expansions = 0
        fun load() = cache.load(path) { expansions++; listOf(it) }
        try {
            java.nio.file.Files.writeString(path, "minecraft:coal: {all: 1}")
            val first = load()
            assertSame(first, load())
            assertEquals(1, expansions)
            val date = java.nio.file.Files.getLastModifiedTime(path)
            java.nio.file.Files.writeString(path, "minecraft:coal: {all: 2}")
            java.nio.file.Files.setLastModifiedTime(path, date)
            val changed = load()
            assertEquals("2", changed.price("mater", "minecraft:coal").display())
            cache.invalidate()
            assertNotSame(changed, load())
            assertEquals(3, expansions)
            java.nio.file.Files.writeString(path, "minecraft:coal: {all: bad}")
            repeat(2) { assertFails { load() } }
        } finally {
            java.nio.file.Files.deleteIfExists(path)
        }
    }

    @Test fun invalidRules() {
        for (row in listOf(
            """"minecraft:a":{"all":1},"minecraft:A":{"mater":2}""",
            """"minecraft:a":{"all":1,"all":2}""",
            """"minecraft:a":{"wrong":1}""",
            """"minecraft:a":{"all":"1"}"""
        )) assertFails { Prices("{$row}".reader()) }
    }
}
