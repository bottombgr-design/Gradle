package org.netplatform.core.security


import java.security.MessageDigest

/** Holds a sensitive value. Printing it, logging it or putting it in a message shows only a mask. */
class Secret(private val value: String) {
    fun reveal(): String = value

    override fun toString(): String = Redactor.MASK

    override fun equals(other: Any?): Boolean =
        other is Secret && MessageDigest.isEqual(value.toByteArray(), other.value.toByteArray())

    override fun hashCode(): Int = value.hashCode()
}
