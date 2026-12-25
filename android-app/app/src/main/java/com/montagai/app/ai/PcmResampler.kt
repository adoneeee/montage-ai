package com.montagai.app.ai

/**
 * Stateful linear resampler that converts mono float PCM from [inRate] to 16 kHz.
 * Pure Kotlin (no Android APIs) so it can be unit-tested on the JVM.
 */
internal class PcmResampler(inRate: Int) {
    private val step = inRate.toDouble() / MediaInspector.TARGET_RATE
    private var nextPos = 0.0
    private var prev = 0f
    private var n = 0L

    fun process(input: FloatArray, count: Int, out: FloatArray): Int {
        var o = 0
        for (i in 0 until count) {
            val cur = input[i]
            if (n == 0L) {
                if (nextPos <= 0.0 && o < out.size) {
                    out[o++] = cur
                    nextPos += step
                }
            } else {
                while (nextPos <= n.toDouble() && o < out.size) {
                    val frac = (nextPos - (n - 1)).toFloat().coerceIn(0f, 1f)
                    out[o++] = prev + (cur - prev) * frac
                    nextPos += step
                }
            }
            prev = cur
            n++
        }
        return o
    }
}
