package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapNotes
import javax.inject.Inject

/** Wall posts with a place, for the family map (T-154). */
class WallMapNotes @Inject constructor(private val api: WallApi) : MapNotes {
    override suspend fun all(): List<MapNote>? = api.places()
}
