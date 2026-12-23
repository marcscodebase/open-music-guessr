package com.openmusicguessr.app.core.source

import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicSourceRegistry @Inject constructor(
    private val sources: Set<@JvmSuppressWildcards MusicSource>,
) {
    fun all(): List<MusicSource> = sources.sortedBy { it.id.value }

    fun get(id: MusicSourceId): MusicSource? = sources.firstOrNull { it.id == id }

    fun get(id: String): MusicSource? = get(MusicSourceId(id))

    fun require(id: MusicSourceId): MusicSource =
        get(id) ?: error("Unknown MusicSource: ${id.value}")
}
