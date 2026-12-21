package io.github.rt993.firetvjellyfin.data

import androidx.compose.runtime.mutableStateListOf
import org.jellyfin.sdk.model.UUID

/**
 * Items deleted from the server in this session. Screens that keep their own lists in memory
 * (Home's rows, a library grid) filter these out, so a deleted film doesn't linger on screen until
 * the next refresh. Snapshot state, so Compose screens update on their own.
 */
object DeletedItems {
    private val ids = mutableStateListOf<UUID>()

    fun add(id: UUID) {
        if (id !in ids) ids.add(id)
    }

    /** True if [id] was deleted, or belongs to a deleted series ([seriesId]). */
    fun contains(id: UUID, seriesId: UUID? = null): Boolean = id in ids || (seriesId != null && seriesId in ids)
}
