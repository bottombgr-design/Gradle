package org.netplatform.designsystem.components


/**
 * Scales samples to 0..1 against the largest one. Negative and non-finite samples count
 * as zero. An all-zero series stays flat at zero.
 */
fun normalizeSamples(samples: List<Float>): List<Float> {
    val clean = samples.map { if (it.isFinite() && it > 0f) it else 0f }
    val peak = clean.maxOrNull() ?: return emptyList()
    return if (peak == 0f) clean else clean.map { it / peak }
}
