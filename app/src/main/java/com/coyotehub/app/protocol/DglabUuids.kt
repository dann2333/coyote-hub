package com.coyotehub.app.protocol

import com.coyotehub.app.data.DeviceType
import java.util.UUID

object DglabUuids {
    // Standard 16-bit base UUID (V3, Pawprint, Civet, Opossum)
    private fun std(shortHex: String): UUID =
        UUID.fromString("0000$shortHex-0000-1000-8000-00805f9b34fb")

    // Coyote V2 custom base UUID: 955Axxxx-0FE2-F5AA-A094-84B8D4F3E8AD
    private fun v2(shortHex: String): UUID =
        UUID.fromString("955a$shortHex-0fe2-f5aa-a094-84b8d4f3e8ad")

    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // V3 / Accessories shared control service
    val SERVICE_CTRL_180C: UUID = std("180c")
    val CHAR_WRITE_150A: UUID = std("150a")
    val CHAR_NOTIFY_150B: UUID = std("150b")

    // Battery & Version service
    val SERVICE_INFO_180A: UUID = std("180a")
    val CHAR_BATTERY_1500: UUID = std("1500")
    val CHAR_VERSION_1501: UUID = std("1501")

    // Coyote V2 services & characteristics
    val V2_SERVICE_BATTERY_180A: UUID = v2("180a")
    val V2_CHAR_BATTERY_1500: UUID = v2("1500")
    val V2_SERVICE_PWM_180B: UUID = v2("180b")
    val V2_CHAR_PWM_AB2_1504: UUID = v2("1504")
    val V2_CHAR_PWM_B34_1505: UUID = v2("1505")
    val V2_CHAR_PWM_A34_1506: UUID = v2("1506")
    val V2_CHAR_STRENGTH_CONFIG_1507: UUID = v2("1507")

    // Official advertised Bluetooth names
    const val NAME_COYOTE_V3 = "47L121000"
    const val NAME_COYOTE_V2 = "D-LAB ESTIM01"
    const val NAME_PAWPRINT_V10 = "47L120100"
    const val NAME_PAWPRINT_V11 = "47L120300"
    const val NAME_PAWPRINT_V20 = "47L120500"
    const val NAME_CIVET = "47L124000"
    const val NAME_OPOSSUM = "47L127000"

    val KNOWN_NAMES = setOf(
        NAME_COYOTE_V3,
        NAME_COYOTE_V2,
        NAME_PAWPRINT_V10,
        NAME_PAWPRINT_V11,
        NAME_PAWPRINT_V20,
        NAME_CIVET,
        NAME_OPOSSUM
    )

    fun detectTypeByName(name: String?): DeviceType? {
        if (name.isNullOrBlank()) return null
        val n = name.trim().uppercase()
        return when {
            n.startsWith(NAME_COYOTE_V3) -> DeviceType.COYOTE_V3
            n.startsWith(NAME_COYOTE_V2) -> DeviceType.COYOTE_V2
            n.startsWith(NAME_PAWPRINT_V20) -> DeviceType.PAWPRINT_V2
            n.startsWith(NAME_PAWPRINT_V11) || n.startsWith(NAME_PAWPRINT_V10) -> DeviceType.PAWPRINT_V1
            n.startsWith(NAME_CIVET) -> DeviceType.CIVET
            n.startsWith(NAME_OPOSSUM) -> DeviceType.OPOSSUM
            else -> null
        }
    }
}

fun ByteArray.toHexString(): String =
    joinToString("") { "%02X".format(it) }

fun String.hexToByteArray(): ByteArray {
    val clean = replace(" ", "").replace("0x", "", ignoreCase = true).replace("-", "")
    require(clean.length % 2 == 0) { "Hex string length must be even: $this" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}
