package com.coyotehub.app

import com.coyotehub.app.protocol.CivetProtocol
import com.coyotehub.app.protocol.OpossumProtocol
import com.coyotehub.app.protocol.PawprintProtocol
import com.coyotehub.app.protocol.hexToByteArray
import com.coyotehub.app.protocol.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessoriesProtocolTest {

    @Test
    fun verifyPawprintOfficialExamples() {
        assertEquals("5001000000000000000000000000000000", PawprintProtocol.buildNoTrigger(1).toHexString())
        assertEquals(
            "50010307001E0032000A14321414000000",
            PawprintProtocol.buildRandomReaction(1, 7, 30, 50, 10, 20, 50, 20, 20).toHexString()
        )
        assertEquals(
            "500104053C025000000000000000000258",
            PawprintProtocol.buildProbability(1, listOf(5 to 60, 2 to 80), 600).toHexString()
        )
        assertEquals(
            "50010514CF14321414050A32141E283C78",
            PawprintProtocol.buildButtonAndAngle(1, 20, true, 3, 6, 20, 50, 20, 20, 5, 10 to 50, 20 to 30, 40 to 60, 120).toHexString()
        )
        // V2 光敏 + 按钮官方示例
        assertEquals(
            "500111A3010A141E2803A97E8209000000",
            PawprintProtocol.buildV2LightAndButton(1, 0xA3, true, 10, 20, 30, 40, 3, 1, 2, 5, 126, 130, 9).toHexString()
        )
        // F1 0x61 角度结果官方示例
        val ang = PawprintProtocol.parseMessage("F161FFEC0028FFC4003CFF81000A".hexToByteArray())
            as PawprintProtocol.IncomingMessage.AutoAngleResultF1
        assertEquals(-10, ang.xMin)
        assertEquals(20, ang.xMax)
        assertEquals(-30, ang.yMin)
        assertEquals(30, ang.yMax)
        assertEquals(-63, ang.zMin)
        assertEquals(5, ang.zMax)

        // F1 0x81 光敏结果官方示例
        val light = PawprintProtocol.parseMessage("F1813FC0000042480000".hexToByteArray())
            as PawprintProtocol.IncomingMessage.AutoLightResultF1
        assertEquals(1.5f, light.lightMin, 0.01f)
        assertEquals(50.0f, light.lightMax, 0.01f)
    }

    @Test
    fun verifyCivetOfficialExamples() {
        // bytes = 1603 -> 7.90 kPa, A806 -> 17.04 kPa
        val p1 = CivetProtocol.parseD0("D001000000000000160300000000000000".hexToByteArray())
        assertNotNull(p1)
        assertEquals(7.90f, p1!!.pressureKpa, 0.01f)

        val p2 = CivetProtocol.parseD0("D001000000000000A80600000000000000".hexToByteArray())
        assertEquals(17.04f, p2!!.pressureKpa, 0.01f)

        assertEquals("66000000000000000000000002", CivetProtocol.buildResetPressure().toHexString())
        assertEquals("66000000000000000000030000", CivetProtocol.buildRotateScreen(3).toHexString())
    }

    @Test
    fun verifyOpossumOfficialExamples() {
        assertEquals("B3A0FF", OpossumProtocol.buildStrengthB3Legacy(160, null).toHexString())
        assertEquals("B30A14", OpossumProtocol.buildStrengthB3Legacy(10, 20).toHexString())
        assertEquals(
            "B300010A1014",
            OpossumProtocol.buildStrengthB3V4(0, OpossumProtocol.StrengthOp.INCREASE, 10, OpossumProtocol.StrengthOp.DECREASE, 20).toHexString()
        )
        assertEquals(
            "B2FFFF00FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF08090A14",
            OpossumProtocol.buildDisplayB2(10, 20).toHexString()
        )
        // HOME (bit 2) + A (bit 13) -> 0x2004 -> little-endian 04 20
        val btn = OpossumProtocol.parseD0("D0010420000000000000000000000000".hexToByteArray())
        assertNotNull(btn)
        assertTrue("HOME" in btn!!.pressedButtons)
        assertTrue("A" in btn.pressedButtons)
    }
}
