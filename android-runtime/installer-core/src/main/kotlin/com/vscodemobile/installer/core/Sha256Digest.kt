package com.vscodemobile.installer.core

import java.security.MessageDigest

@JvmInline
value class Sha256Digest private constructor(val value: String) {

    fun matches(content: ByteArray): Boolean {
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(content)
            .toHexString()
        return MessageDigest.isEqual(
            value.hexToBytes(),
            actual.hexToBytes()
        )
    }

    override fun toString(): String = "sha256:$value"

    companion object {
        private val HEX = Regex("^[a-f0-9]{64}$")

        fun parse(reference: String): Sha256Digest {
            val hex = reference.removePrefix("sha256:")
            require(HEX.matches(hex)) {
                "Invalid SHA-256 digest: expected 64 lowercase hexadecimal characters"
            }
            return Sha256Digest(hex)
        }

        fun from(content: ByteArray): Sha256Digest {
            val hex = MessageDigest.getInstance("SHA-256")
                .digest(content)
                .toHexString()
            return Sha256Digest(hex)
        }
    }
}

private fun ByteArray.toHexString(): String =
    joinToString(separator = "") { byte -> "%02x".format(byte) }

private fun String.hexToBytes(): ByteArray =
    chunked(2).map { it.toInt(16).toByte() }.toByteArray()
