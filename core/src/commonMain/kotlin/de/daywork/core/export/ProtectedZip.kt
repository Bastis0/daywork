package de.daywork.core.export

/** A ZIP holding [content] as [entryName], readable only with [password]. The caller wipes [password]. */
expect fun protectedZip(entryName: String, content: ByteArray, password: CharArray): ByteArray
