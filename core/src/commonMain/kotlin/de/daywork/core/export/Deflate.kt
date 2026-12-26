package de.daywork.core.export

/** zlib stream (PDF FlateDecode). */
internal expect fun deflate(bytes: ByteArray): ByteArray
