package com.siercorp.samusic

/**
 * SAMUSIC commercial feature map.
 * Test APKs keep every feature available. Change TEST_MODE_UNLOCK_ALL to false
 * only when the Play Store entitlement flow is ready.
 */
enum class SamusicPlan { BASIC, PLUS, PREMIUM }

enum class SamusicFeature {
    ADD_GENRE, CREATE_PLAYLIST, LIBRARY, GENRES, REFRESH, SEARCH, NOTIFICATIONS, SETTINGS, PROFILE,
    VIDEO_TO_MP3, SAMUSIC_FOLDER, WHATSAPP_AUDIO, IMPORT_MUSIC, CLOUD, UPLOAD_TO_CLOUD
}

object SamusicPlans {
    const val TEST_MODE_UNLOCK_ALL = true

    val features = mapOf(
        SamusicPlan.BASIC to setOf(
            SamusicFeature.ADD_GENRE, SamusicFeature.CREATE_PLAYLIST, SamusicFeature.LIBRARY,
            SamusicFeature.GENRES, SamusicFeature.REFRESH, SamusicFeature.SEARCH,
            SamusicFeature.NOTIFICATIONS, SamusicFeature.SETTINGS, SamusicFeature.PROFILE
        ),
        SamusicPlan.PLUS to setOf(
            SamusicFeature.ADD_GENRE, SamusicFeature.CREATE_PLAYLIST, SamusicFeature.LIBRARY,
            SamusicFeature.GENRES, SamusicFeature.REFRESH, SamusicFeature.SEARCH,
            SamusicFeature.NOTIFICATIONS, SamusicFeature.SETTINGS, SamusicFeature.PROFILE,
            SamusicFeature.VIDEO_TO_MP3, SamusicFeature.SAMUSIC_FOLDER, SamusicFeature.WHATSAPP_AUDIO
        ),
        SamusicPlan.PREMIUM to SamusicFeature.values().toSet()
    )

    fun isAvailable(feature: SamusicFeature, plan: SamusicPlan): Boolean =
        TEST_MODE_UNLOCK_ALL || feature in (features[plan] ?: emptySet())
}
