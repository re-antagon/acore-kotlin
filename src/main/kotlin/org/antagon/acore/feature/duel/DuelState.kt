package org.antagon.acore.feature.duel

import org.bukkit.GameMode
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player

/** Capture before changing mode, equipment or effects. */
internal class DuelState(p: Player) {
    private val mode = p.gameMode
    private val flight = p.allowFlight
    private val flying = p.isFlying
    private val invulnerable = p.isInvulnerable
    private val effects = p.activePotionEffects.toList()
    private val health = p.health
    private val absorption = p.absorptionAmount
    private val food = p.foodLevel
    private val saturation = p.saturation
    private val exhaustion = p.exhaustion
    private val started = System.currentTimeMillis()

    fun prepare(p: Player) {
        p.gameMode = GameMode.SURVIVAL
        check(p.gameMode == GameMode.SURVIVAL) { "Survival mode denied" }
        p.isFlying = false
        p.allowFlight = false
        p.isInvulnerable = false
        p.isGliding = false
        p.isSprinting = false
        p.velocity = org.bukkit.util.Vector()
        p.activePotionEffects.forEach { p.removePotionEffect(it.type) }
        p.absorptionAmount = 0.0
        p.health = p.getAttribute(Attribute.MAX_HEALTH)!!.value
        p.foodLevel = 20
        p.saturation = 20f
        p.exhaustion = 0f
        p.remainingAir = p.maximumAir
        p.fireTicks = 0
        p.freezeTicks = 0
        p.fallDistance = 0f
        p.noDamageTicks = 0
    }

    fun restore(p: Player, died: Boolean) {
        p.gameMode = mode
        p.allowFlight = flight
        p.isFlying = flying && flight
        p.isInvulnerable = invulnerable
        if (died || p.isDead) return
        p.activePotionEffects.forEach { p.removePotionEffect(it.type) }
        val elapsed = ((System.currentTimeMillis() - started) / 50).toInt().coerceAtLeast(0)
        for (effect in effects) {
            if (effect.isInfinite) p.addPotionEffect(effect)
            else if (effect.duration > elapsed) p.addPotionEffect(effect.withDuration(effect.duration - elapsed))
        }
        p.health = health.coerceAtMost(p.getAttribute(Attribute.MAX_HEALTH)!!.value)
        p.absorptionAmount = absorption
        p.foodLevel = food
        p.saturation = saturation
        p.exhaustion = exhaustion
        p.fireTicks = 0
        p.freezeTicks = 0
        p.fallDistance = 0f
    }
}
