package com.coyotehub.app

import com.coyotehub.app.protocol.CoyoteV3Protocol
import com.coyotehub.app.protocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CoyoteV3ProtocolTest {

    @Test
    fun verifyOfficialB0ExampleNo1() {
        // 官方示例 No.1: 0xB00000000A0A0A0A000A141E0000000000000065
        val pkt = CoyoteV3Protocol.buildB0(
            sequenceNumber = 0,
            modeA = CoyoteV3Protocol.IntensityMode.NO_CHANGE,
            modeB = CoyoteV3Protocol.IntensityMode.NO_CHANGE,
            strengthA = 0,
            strengthB = 0,
            pulseA = CoyoteV3Protocol.ChannelPulse(intArrayOf(10, 10, 10, 10), intArrayOf(0, 10, 20, 30)),
            pulseB = CoyoteV3Protocol.ChannelPulse.silenced()
        )
        assertEquals("B00000000A0A0A0A000A141E0000000000000065", pkt.toHexString())
    }

    @Test
    fun verifyOfficialB0ExampleNo2Step4() {
        // 官方示例 No.2 Step4: 0xB0140A00283C5064645A5A5A0000000000000065
        val pkt = CoyoteV3Protocol.buildB0(
            sequenceNumber = 1,
            modeA = CoyoteV3Protocol.IntensityMode.INCREASE,
            modeB = CoyoteV3Protocol.IntensityMode.NO_CHANGE,
            strengthA = 10,
            strengthB = 0,
            pulseA = CoyoteV3Protocol.ChannelPulse(intArrayOf(40, 60, 80, 100), intArrayOf(100, 90, 90, 90)),
            pulseB = CoyoteV3Protocol.ChannelPulse.silenced()
        )
        assertEquals("B0140A00283C5064645A5A5A0000000000000065", pkt.toHexString())
    }

    @Test
    fun verifyOfficialBFExample() {
        // 官方示例: BF 96 1E A0 64 00 32
        val bf = CoyoteV3Protocol.buildBF(150, 30, 160, 100, 0, 50)
        assertEquals("BF961EA0640032", bf.toHexString())
    }

    @Test
    fun verifyOfficialFrequencyCompression() {
        assertEquals(10, CoyoteV3Protocol.compressFrequency(10))
        assertEquals(100, CoyoteV3Protocol.compressFrequency(100))
        assertEquals(100, CoyoteV3Protocol.compressFrequency(101))
        assertEquals(102, CoyoteV3Protocol.compressFrequency(110))
        assertEquals(120, CoyoteV3Protocol.compressFrequency(200))
        assertEquals(146, CoyoteV3Protocol.compressFrequency(333))
        assertEquals(180, CoyoteV3Protocol.compressFrequency(500))
        assertEquals(200, CoyoteV3Protocol.compressFrequency(601))
        assertEquals(205, CoyoteV3Protocol.compressFrequency(650))
        assertEquals(215, CoyoteV3Protocol.compressFrequency(750))
        assertEquals(240, CoyoteV3Protocol.compressFrequency(1000))
    }

    @Test
    fun verifyB1ParserAndSequencerTimeoutDiscardsPositiveDeltas() {
        val b1 = CoyoteV3Protocol.parseB1(byteArrayOf(0xB1.toByte(), 0x05, 18, 22))
        assertNotNull(b1)
        assertEquals(5, b1!!.sequenceNumber)
        assertEquals(18, b1.strengthA)
        assertEquals(22, b1.strengthB)

        val seq = CoyoteV3Protocol.StrengthSequencer()
        seq.accumulatedDeltaA = 3
        val first = seq.nextPacketParams(1000L)
        assertEquals(1, first.first)
        // 未收到 B1 前累加正向值，超时后应被丢弃而非误拉高
        seq.accumulatedDeltaA = 5
        val timedOut = seq.nextPacketParams(3000L)
        assertEquals(0, timedOut.first)
        assertEquals(0, seq.accumulatedDeltaA)
    }
}
