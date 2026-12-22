package com.openmusicguessr.app.feature.scanner

enum class ScannerMode {
    HITSTER_CARD,
    WIREGUARD_QR,
    ;

    companion object {
        fun fromName(name: String?): ScannerMode =
            entries.firstOrNull { it.name == name } ?: HITSTER_CARD
    }
}
