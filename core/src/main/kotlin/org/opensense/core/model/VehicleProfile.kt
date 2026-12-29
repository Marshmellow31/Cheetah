package org.opensense.core.model

/** The user's XUV500. Every connection uses the newer BlueSense protocol; the variant only explains what a car can never send. */
data class VehicleProfile(val variant: String) {
    init { require(variant in VARIANTS) }
    val label: String get() = "XUV500 $variant"
    /** Whether Mahindra fitted tyre sensors (Tyre-Tronics); null where no source says so for certain. From the 2018 brochure and the 2015 launch lists, see docs/compatibility.md. */
    val tyreSensors: Boolean? get() = when (variant) { "W5", "W7" -> false; "W9", "W11", "W11 (O)", "G AT" -> true; else -> null }
    companion object {
        /** Built 2015 to early 2018, then from April 2018 on. */
        val VARIANTS = listOf("W4", "W6", "W8", "W10", "W3", "W5", "W7", "W9", "W11", "W11 (O)", "G AT", "Other / unsure")
    }
}
