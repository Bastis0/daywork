package de.daywork.core.model

import kotlin.jvm.JvmInline
import kotlin.random.Random
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable

/** Identifies one installation, e.g. `Pixel-8_a3f2`. Used as folder name on the share. */
@JvmInline
@Serializable
value class DeviceId(val value: String) {
    companion object {
        private const val MAX_NAME = 24

        fun create(name: String, random: Random = Random): DeviceId {
            val clean = name.map { if (it.isLetterOrDigit() && it.code < 128 || it == '-') it else '-' }
                .joinToString("").trimStart('-').ifEmpty { "device" }.take(MAX_NAME)
            val suffix = random.nextInt(0x10000).toString(16).padStart(4, '0')
            return DeviceId("${clean}_$suffix")
        }
    }
}

/** Identifies a section, absence, quest, timer or event. */
@JvmInline
@Serializable
value class EntityId(val value: String) {
    companion object {
        fun random(): EntityId = EntityId(Uuid.random().toString())
    }
}
