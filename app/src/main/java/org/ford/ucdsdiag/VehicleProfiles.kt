package org.ford.ucdsdiag

data class VehicleProfile(
    val id: String,
    val name: String,
    val shortName: String,
    val years: String,
    val supportsAsBuilt: Boolean,
    val modules: List<CanModuleTarget>
)

object VehicleProfiles {
    val focus2 = VehicleProfile(
        id = "ford_focus2",
        name = "Ford Focus 2 / C-Max",
        shortName = "Focus 2",
        years = "2005–2011",
        supportsAsBuilt = true,
        modules = listOf(
            CanModuleTarget(
                txId = 0x7E0,
                rxId = 0x7E8,
                name = "PCM (Двигатель)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "05a9915cf8f76039e6d11cc392",
                preRequestHex = "0529d6cf2ee83a435dde3c90c1"
            ),
            CanModuleTarget(
                txId = 0x7E1,
                rxId = 0x7E9,
                name = "TCM (АКПП)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "05e9db18b5d38ffb041d20b2f9"
            ),
            CanModuleTarget(
                txId = 0x760,
                rxId = 0x768,
                name = "ABS (Тормозная система)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "0589486ae803e758ff629352b4"
            ),
            CanModuleTarget(
                txId = 0x720,
                rxId = 0x728,
                name = "IPC (Приборная панель)",
                bus = CanBusType.HS_CAN,
                sessionRequestHex = "050936a42425174e17a8756584"
            ),
            CanModuleTarget(
                txId = 0x726,
                rxId = 0x72E,
                name = "BCM / GEM (Кузовной модуль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "058a354dc48f46a4175cc15a0e"
            ),
            CanModuleTarget(
                txId = 0x727,
                rxId = 0x72F,
                name = "ACM (Аудиомодуль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "058a28cbcbf11d045d3a51986a"
            ),
            CanModuleTarget(
                txId = 0x737,
                rxId = 0x73F,
                name = "RCM / SRS (Подушки безопасности)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05eab3aae3070954c76254b7ce"
            ),
            CanModuleTarget(
                txId = 0x740,
                rxId = 0x748,
                name = "PDM (Дверь пассажира)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "052a734d968498c0ebaaf88813"
            ),
            CanModuleTarget(
                txId = 0x741,
                rxId = 0x749,
                name = "DDM (Дверь водителя)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05ca2662732fc456f970fbb020"
            ),
            CanModuleTarget(
                txId = 0x742,
                rxId = 0x74A,
                name = "HVAC (Климат-контроль)",
                bus = CanBusType.MS_CAN,
                sessionRequestHex = "05aaab0d45974e7c9db35bb187"
            )
        )
    )

    val focus3 = VehicleProfile(
        id = "ford_focus3",
        name = "Ford Focus 3",
        shortName = "Focus 3",
        years = "2011–2018",
        supportsAsBuilt = true,
        modules = listOf(
            CanModuleTarget(0x7E0, 0x7E8, "PCM (Двигатель)", CanBusType.HS_CAN),
            CanModuleTarget(0x7E1, 0x7E9, "TCM (PowerShift / АКПП)", CanBusType.HS_CAN),
            CanModuleTarget(0x760, 0x768, "ABS / ESP", CanBusType.HS_CAN),
            CanModuleTarget(0x730, 0x738, "PSCM (Электроусилитель руля)", CanBusType.HS_CAN),
            CanModuleTarget(0x726, 0x72E, "BCMii (Кузовной модуль)", CanBusType.HS_CAN),
            CanModuleTarget(0x720, 0x728, "IPC (Приборная панель)", CanBusType.HS_CAN),
            CanModuleTarget(0x737, 0x73F, "RCM / SRS (Подушки)", CanBusType.HS_CAN),
            CanModuleTarget(0x7D0, 0x7D8, "APIM (SYNC / Мультимедиа)", CanBusType.HS_CAN),
            CanModuleTarget(0x727, 0x72F, "ACM (Аудиомодуль)", CanBusType.MS_CAN),
            CanModuleTarget(0x733, 0x73B, "HVAC (Климат-контроль)", CanBusType.MS_CAN),
            CanModuleTarget(0x740, 0x748, "DDM (Дверь водителя)", CanBusType.MS_CAN),
            CanModuleTarget(0x741, 0x749, "PDM (Дверь пассажира)", CanBusType.MS_CAN)
        )
    )

    val mondeo4 = VehicleProfile(
        id = "ford_mondeo4",
        name = "Ford Mondeo 4 / S-Max",
        shortName = "Mondeo 4",
        years = "2007–2014",
        supportsAsBuilt = true,
        modules = listOf(
            CanModuleTarget(0x7E0, 0x7E8, "PCM (Двигатель)", CanBusType.HS_CAN),
            CanModuleTarget(0x7E1, 0x7E9, "TCM (АКПП / PowerShift)", CanBusType.HS_CAN),
            CanModuleTarget(0x760, 0x768, "ABS / ESP", CanBusType.HS_CAN),
            CanModuleTarget(0x726, 0x72E, "BCMii (Кузовной модуль)", CanBusType.HS_CAN),
            CanModuleTarget(0x737, 0x73F, "RCM / SRS (Подушки)", CanBusType.HS_CAN),
            CanModuleTarget(0x720, 0x728, "IPC (Convers+ / Приборка)", CanBusType.MS_CAN),
            CanModuleTarget(0x733, 0x73B, "HVAC (Климат-контроль)", CanBusType.MS_CAN),
            CanModuleTarget(0x727, 0x72F, "ACM (Аудиомодуль)", CanBusType.MS_CAN),
            CanModuleTarget(0x740, 0x748, "DDM (Дверь водителя)", CanBusType.MS_CAN),
            CanModuleTarget(0x741, 0x749, "PDM (Дверь пассажира)", CanBusType.MS_CAN)
        )
    )

    val kuga = VehicleProfile(
        id = "ford_kuga",
        name = "Ford Kuga 1 / 2",
        shortName = "Kuga",
        years = "2008–2019",
        supportsAsBuilt = true,
        modules = listOf(
            CanModuleTarget(0x7E0, 0x7E8, "PCM (Двигатель)", CanBusType.HS_CAN),
            CanModuleTarget(0x7E1, 0x7E9, "TCM (АКПП / PowerShift)", CanBusType.HS_CAN),
            CanModuleTarget(0x703, 0x70B, "AWD (Полный привод)", CanBusType.HS_CAN),
            CanModuleTarget(0x760, 0x768, "ABS / ESP", CanBusType.HS_CAN),
            CanModuleTarget(0x730, 0x738, "PSCM (Электроусилитель руля)", CanBusType.HS_CAN),
            CanModuleTarget(0x726, 0x72E, "BCM (Кузовной модуль)", CanBusType.HS_CAN),
            CanModuleTarget(0x720, 0x728, "IPC (Приборная панель)", CanBusType.HS_CAN),
            CanModuleTarget(0x737, 0x73F, "RCM / SRS (Подушки)", CanBusType.HS_CAN),
            CanModuleTarget(0x733, 0x73B, "HVAC (Климат-контроль)", CanBusType.MS_CAN),
            CanModuleTarget(0x727, 0x72F, "ACM (Аудиомодуль)", CanBusType.MS_CAN)
        )
    )

    val fiesta = VehicleProfile(
        id = "ford_fiesta",
        name = "Ford Fiesta Mk7 / EcoSport",
        shortName = "Fiesta",
        years = "2008–2017",
        supportsAsBuilt = true,
        modules = listOf(
            CanModuleTarget(0x7E0, 0x7E8, "PCM (Двигатель)", CanBusType.HS_CAN),
            CanModuleTarget(0x7E1, 0x7E9, "TCM (АКПП / PowerShift)", CanBusType.HS_CAN),
            CanModuleTarget(0x760, 0x768, "ABS / ESP", CanBusType.HS_CAN),
            CanModuleTarget(0x730, 0x738, "PSCM (Электроусилитель руля)", CanBusType.HS_CAN),
            CanModuleTarget(0x726, 0x72E, "BCM (Кузовной модуль)", CanBusType.HS_CAN),
            CanModuleTarget(0x720, 0x728, "IPC (Приборная панель)", CanBusType.HS_CAN),
            CanModuleTarget(0x737, 0x73F, "RCM / SRS (Подушки)", CanBusType.HS_CAN),
            CanModuleTarget(0x727, 0x72F, "ACM (Аудиомодуль)", CanBusType.MS_CAN)
        )
    )

    val genericObd2 = VehicleProfile(
        id = "generic_obd2",
        name = "Универсальный OBD-II (CAN)",
        shortName = "OBD-II",
        years = "Любые авто 2006+",
        supportsAsBuilt = false,
        modules = listOf(
            CanModuleTarget(0x7E0, 0x7E8, "ECU #1 (Двигатель OBD-II)", CanBusType.HS_CAN),
            CanModuleTarget(0x7E1, 0x7E9, "ECU #2 (АКПП OBD-II)", CanBusType.HS_CAN),
            CanModuleTarget(0x7DF, 0x7E8, "Broadcast (Общий опрос OBD-II)", CanBusType.HS_CAN)
        )
    )

    val all: List<VehicleProfile> = listOf(
        focus2,
        focus3,
        mondeo4,
        kuga,
        fiesta,
        genericObd2
    )

    fun byId(id: String?): VehicleProfile {
        return all.firstOrNull { it.id == id } ?: focus2
    }
}
