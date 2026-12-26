package de.daywork.core.sync

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO

internal actual fun defaultEngine(): HttpClientEngine = CIO.create()
