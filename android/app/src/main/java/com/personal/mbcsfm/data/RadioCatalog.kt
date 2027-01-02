package com.personal.mbcsfm.data

enum class Broadcaster(val displayName: String) {
    MBC("MBC"),
    KBS("KBS"),
    SBS("SBS")
}

data class RadioStation(
    val id: String,
    val broadcaster: Broadcaster,
    val shortName: String,
    val fullName: String,
    val frequency: String,
    val streamCode: String,
    val metadataCode: String,
    val scheduleCode: String = "",
    val empathyCode: String = "",
    val supportsSongApi: Boolean = false
)

object RadioCatalog {
    val stations: List<RadioStation> = listOf(
        // MBC (3)
        RadioStation(
            id = "mbc_sfm",
            broadcaster = Broadcaster.MBC,
            shortName = "표준FM",
            fullName = "MBC 표준FM",
            frequency = "95.9 MHz",
            streamCode = "sfm",
            metadataCode = "STFM",
            supportsSongApi = true
        ),
        RadioStation(
            id = "mbc_mfm",
            broadcaster = Broadcaster.MBC,
            shortName = "FM4U",
            fullName = "MBC FM4U",
            frequency = "91.9 MHz",
            streamCode = "mfm",
            metadataCode = "FM4U",
            supportsSongApi = true
        ),
        RadioStation(
            id = "mbc_chm",
            broadcaster = Broadcaster.MBC,
            shortName = "올댓뮤직",
            fullName = "MBC 올댓뮤직",
            frequency = "디지털 채널",
            streamCode = "chm",
            metadataCode = "CHAM",
            supportsSongApi = true
        ),

        // KBS (6)
        RadioStation(
            id = "kbs_21",
            broadcaster = Broadcaster.KBS,
            shortName = "1라디오",
            fullName = "KBS 1라디오",
            frequency = "97.3 MHz",
            streamCode = "21",
            metadataCode = "21"
        ),
        RadioStation(
            id = "kbs_22",
            broadcaster = Broadcaster.KBS,
            shortName = "해피FM",
            fullName = "KBS 2라디오 해피FM",
            frequency = "106.1 MHz",
            streamCode = "22",
            metadataCode = "22"
        ),
        RadioStation(
            id = "kbs_23",
            broadcaster = Broadcaster.KBS,
            shortName = "3라디오",
            fullName = "KBS 3라디오 사랑의 소리",
            frequency = "104.9 MHz",
            streamCode = "23",
            metadataCode = "23"
        ),
        RadioStation(
            id = "kbs_24",
            broadcaster = Broadcaster.KBS,
            shortName = "클래식FM",
            fullName = "KBS 1FM 클래식FM",
            frequency = "93.1 MHz",
            streamCode = "24",
            metadataCode = "24"
        ),
        RadioStation(
            id = "kbs_25",
            broadcaster = Broadcaster.KBS,
            shortName = "쿨FM",
            fullName = "KBS 2FM 쿨FM",
            frequency = "89.1 MHz",
            streamCode = "25",
            metadataCode = "25"
        ),
        RadioStation(
            id = "kbs_26",
            broadcaster = Broadcaster.KBS,
            shortName = "한민족방송",
            fullName = "KBS 한민족방송",
            frequency = "AM 972 kHz",
            streamCode = "26",
            metadataCode = "26"
        ),

        // SBS (3)
        RadioStation(
            id = "sbs_powerfm",
            broadcaster = Broadcaster.SBS,
            shortName = "파워FM",
            fullName = "SBS 파워FM",
            frequency = "107.7 MHz",
            streamCode = "powerpc/powerfm",
            metadataCode = "S07",
            scheduleCode = "Power",
            empathyCode = "powerfm",
            supportsSongApi = true
        ),
        RadioStation(
            id = "sbs_lovefm",
            broadcaster = Broadcaster.SBS,
            shortName = "러브FM",
            fullName = "SBS 러브FM",
            frequency = "103.5 MHz",
            streamCode = "lovepc/lovefm",
            metadataCode = "S08",
            scheduleCode = "Love",
            empathyCode = "lovefm",
            supportsSongApi = true
        ),
        RadioStation(
            id = "sbs_gorillam",
            broadcaster = Broadcaster.SBS,
            shortName = "고릴라디오M",
            fullName = "SBS 고릴라디오M",
            frequency = "디지털 채널",
            streamCode = "sbsdmbpc/sbsdmb",
            metadataCode = "S19",
            scheduleCode = "",
            empathyCode = "gorealram",
            supportsSongApi = true
        )
    )

    val defaultStation: RadioStation = stations.first()

    fun findById(id: String?): RadioStation {
        if (id.isNullOrBlank()) return defaultStation
        return stations.firstOrNull { it.id == id } ?: defaultStation
    }

    fun stationsFor(broadcaster: Broadcaster): List<RadioStation> =
        stations.filter { it.broadcaster == broadcaster }
}
