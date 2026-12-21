package com.mobile.call.tracking.data.local.entity

import androidx.room.Embedded
import androidx.room.Relation

/**
 * Room relation projection pairing a [CallLogEntity] with all associated
 * [RecordingEntity] records via [CallLogEntity.eventId].
 */
data class CallLogWithRecordings(
    @Embedded
    val callLog: CallLogEntity,

    @Relation(
        parentColumn = "event_id",
        entityColumn = "call_event_id"
    )
    val recordings: List<RecordingEntity>
)
