package com.facebeauty.sample

import com.facebeauty.BeautyCatalog
import com.facebeauty.BeautyParams
import com.facebeauty.MakeupLook
import com.facebeauty.Stickers

/**
 * Named looks for testing every effect on video: each is the live panel's starting look
 * ([BeautyCatalog.liveDefaults]) with one thing changed, so a recording shows that one effect.
 * Groups expand to several looks: `skin`, `image`, `makeup`, `brows`, `stickers`, `all`.
 */
object TestLooks {

    private val looks: Map<String, () -> BeautyParams> = linkedMapOf<String, () -> BeautyParams>(
        "none" to { BeautyParams.none() },
        "default" to { BeautyCatalog.liveDefaults() },
        "tan" to { live { item("live_tan", 1f) } },
        "acne" to { live { item("live_blemish", 1f) } },
        "bright+" to { live { item("live_brightness", 0.6f) } },
        "bright-" to { live { item("live_brightness", -0.6f) } },
        "contrast+" to { live { item("live_contrast", 0.7f) } },
        "contrast-" to { live { item("live_contrast", -0.7f) } },
        "sat+" to { live { item("live_saturation", 0.8f) } },
        "sat-" to { live { item("live_saturation", -1f) } },
        "warm+" to { live { item("live_warmth", 0.8f) } },
        "warm-" to { live { item("live_warmth", -0.8f) } },
        "brows" to { live { item("live_brows", 1f) } },
        "brows_half" to { live { item("live_brows", 0.5f) } },
        "brow_up" to { live { item("live_brow_lift", 1f) } },
        "brow_down" to { live { item("live_brow_lift", -1f) } },
    ).apply {
        MakeupLook.values().forEach { m -> put(m.id) { live { m.apply(this, 1f) } } }
        Stickers.all().forEach { s -> put("sticker_${s.id}") { live { sticker = s.id } } }
    }

    private val groups: Map<String, List<String>> = mapOf(
        "skin" to listOf("default", "tan", "acne"),
        "image" to listOf("bright+", "bright-", "contrast+", "contrast-", "sat+", "sat-", "warm+", "warm-"),
        "makeup" to MakeupLook.values().map { it.id },
        "brows" to listOf("brows", "brows_half", "brow_up", "brow_down"),
        "stickers" to Stickers.all().map { "sticker_${it.id}" },
        "all" to looks.keys.toList(),
    )

    /** Look names in order, with groups expanded; unknown names are dropped. */
    fun expand(names: List<String>): List<String> =
        names.flatMap { groups[it] ?: listOf(it) }.filter { it in looks }

    fun make(name: String): BeautyParams? = looks[name]?.invoke()

    private fun live(edit: BeautyParams.() -> Unit) = BeautyCatalog.liveDefaults().apply(edit)

    private fun BeautyParams.item(id: String, value: Float) {
        BeautyCatalog.find(id)!!.set(this, value)
    }
}
