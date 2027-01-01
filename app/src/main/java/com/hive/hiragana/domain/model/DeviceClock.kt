package com.hive.hiragana.domain.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** The phone's clock. Unlike [Clock.systemDefaultZone] it follows a time zone changed while the app runs. */
object DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
}
