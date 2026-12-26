package de.daywork.core.export

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

internal actual fun deflate(bytes: ByteArray): ByteArray =
    ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(bytes) } }.toByteArray()
