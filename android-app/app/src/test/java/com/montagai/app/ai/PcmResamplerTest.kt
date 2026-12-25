package com.montagai.app.ai

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmResamplerTest {
    private fun resample(inRate: Int, seconds: Int): FloatArray {
        val resampler = PcmResampler(inRate)
        val totalIn = inRate * seconds
        val chunk = FloatArray(1024)
        val out = FloatArray(16384)
        val all = ArrayList<Float>()
        var i = 0
        while (i < totalIn) {
            var c = 0
            while (c < chunk.size && i < totalIn) {
                val t = i.toDouble() / inRate
                chunk[c++] = sin(2.0 * PI * 440.0 * t).toFloat()
                i++
            }
            val produced = resampler.process(chunk, c, out)
            for (k in 0 until produced) all += out[k]
        }
        return all.toFloatArray()
    }

    @Test
    fun resamples48kTo16k() {
        val out = resample(48000, 2)
        assertTrue("expected ~32000 samples, got ${out.size}", out.size in 31990..32010)
    }

    @Test
    fun keeps16kRate() {
        val out = resample(16000, 1)
        assertTrue("expected ~16000 samples, got ${out.size}", out.size in 15998..16002)
    }

    @Test
    fun upsamples8kTo16k() {
        val out = resample(8000, 1)
        assertTrue("expected ~16000 samples, got ${out.size}", out.size in 15998..16002)
    }

    @Test
    fun resamples44k1To16k() {
        val out = resample(44100, 1)
        assertTrue("expected ~16000 samples, got ${out.size}", out.size in 15995..16005)
    }
}
