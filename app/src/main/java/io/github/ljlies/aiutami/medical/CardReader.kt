// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.nfc.Tag
import android.nfc.tech.IsoDep
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Reads a health card over NFC: only the two small files with the holder's data and the card's
 * number, which need no PIN. It never tries one, nor writes anything.
 */
object CardReader {
    private const val TIMEOUT_MS = 3_000
    private const val OK = 0x9000
    private const val PIECE = 0x80
    /** The personal data's file is of 400 bytes, and what's of use is in the first 240 at most */
    private const val LONGEST = 3 * PIECE

    class NotAHealthCard : Exception()

    /** Throws an [IOException] if the card is moved away, [NotAHealthCard] if it's something else. */
    fun read(tag: Tag): HealthCard {
        val card = IsoDep.get(tag) ?: throw NotAHealthCard()
        return card.use {
            it.connect()
            it.timeout = TIMEOUT_MS
            read(it::transceive)
        }
    }

    fun read(transceive: (ByteArray) -> ByteArray): HealthCard {
        select(transceive, 0x3F00, 0x1000, 0x1003)
        val id = piece(transceive, 0, 16)
        select(transceive, 0x3F00, 0x1100, 0x1102)
        val data = ByteArrayOutputStream()
        while (data.size() < LONGEST) {
            val piece = piece(transceive, data.size(), PIECE)
            if (piece.isEmpty()) break
            data.write(piece)
            HealthCard.parse(data.toByteArray(), id)?.let { return it }
        }
        throw NotAHealthCard()
    }

    /** One step at a time: the way that works on cards of different makers */
    private fun select(transceive: (ByteArray) -> ByteArray, vararg path: Int) {
        for (id in path) {
            val (_, status) = send(transceive, byteArrayOf(0, 0xA4.toByte(), 0, 0, 2, (id shr 8).toByte(), id.toByte()))
            if (status != OK) throw NotAHealthCard()
        }
    }

    private fun piece(transceive: (ByteArray) -> ByteArray, offset: Int, length: Int): ByteArray {
        val (data, status) = send(transceive, byteArrayOf(0, 0xB0.toByte(), (offset shr 8).toByte(), offset.toByte(), length.toByte()))
        if (status != OK) throw NotAHealthCard()
        return data
    }

    private fun send(transceive: (ByteArray) -> ByteArray, command: ByteArray): Pair<ByteArray, Int> {
        val answer = transceive(command)
        if (answer.size < 2) throw IOException("No status")
        val high = answer[answer.size - 2].toInt() and 0xFF
        val low = answer[answer.size - 1].toInt() and 0xFF
        // The card has something to say about the file, which can be left there
        val status = if (high == 0x61) OK else high shl 8 or low
        return answer.copyOf(answer.size - 2) to status
    }
}
