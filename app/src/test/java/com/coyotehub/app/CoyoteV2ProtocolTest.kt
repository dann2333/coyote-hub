package com.coyotehub.app

import com.coyotehub.app.protocol.CoyoteV2Protocol
import com.coyotehub.app.protocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CoyoteV2ProtocolTest {

    @Test
    fun verifyOfficialStrengthExample() {
        // 官方示例: A=10, B=20 -> 100, 200 -> C8 20 03
        val pkt = CoyoteV2Protocol.buildStrengthPacket(10, 20)
        assertEquals("C82003", pkt.toHexString())

        val parsed = CoyoteV2Protocol.parseStrengthPacket(pkt)
        assertNotNull(parsed)
        assertEquals(10, parsed!!.strengthA)
        assertEquals(20, parsed.strengthB)
    }

    @Test
    fun verifyOfficialWaveExamples() {
        // 官方 example_cn.md: 呼吸 & 潮汐
        assertEquals("210100", CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(1, 9, 0)).toHexString())
        assertEquals("21010A", CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(1, 9, 20)).toHexString())
        assertEquals("418101", CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(1, 10, 3)).toHexString())
        assertEquals("E18106", CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(1, 15, 13)).toHexString())
        assertEquals("218506", CoyoteV2Protocol.buildWavePacket(CoyoteV2Protocol.WaveXYZ(1, 41, 13)).toHexString())
    }

    @Test
    fun verifyV2StrengthConfigBytes() {
        assertEquals("0AD007", CoyoteV2Protocol.STRENGTH_CONFIG_BYTES.toHexString())
    }

    @Test
    fun verifyV2ToV3Conversion() {
        val (freq, intensity) = CoyoteV2Protocol.toV3Params(CoyoteV2Protocol.WaveXYZ(5, 95, 20))
        assertEquals(100, freq)
        assertEquals(100, intensity)
    }
}
