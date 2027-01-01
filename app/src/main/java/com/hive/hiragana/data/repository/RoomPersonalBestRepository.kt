package com.hive.hiragana.data.repository

import com.hive.hiragana.data.local.PersonalBestDao
import com.hive.hiragana.data.local.PersonalBestEntity
import com.hive.hiragana.domain.repository.PersonalBestRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** [PersonalBestRepository] backed by Room. */
class RoomPersonalBestRepository(private val dao: PersonalBestDao) : PersonalBestRepository {

    override fun observe(): Flow<Map<String, Long>> =
        dao.observeAll().map { rows -> rows.associate { it.setup to it.millis } }

    override suspend fun record(setup: String, millis: Long, achievedAt: Long): Long? =
        dao.record(PersonalBestEntity(setup, millis, achievedAt))
}
