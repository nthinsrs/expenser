package app.expenser.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PushbackInputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SealedTest {
    private val key = Sealed.keyFrom("correct horse", iterations = 1000)
    private val chunk = 64 * 1024

    private fun seal(data: ByteArray, with: BackupKey = key): ByteArray {
        val out = ByteArrayOutputStream()
        // In uneven pieces, so that they do not line up with the chunks.
        Sealed.writer(out, with).use { w -> data.asList().chunked(10_007).forEach { w.write(it.toByteArray()) } }
        return out.toByteArray()
    }

    private fun open(sealed: ByteArray, with: BackupKey = key): ByteArray =
        Sealed.reader(ByteArrayInputStream(sealed)) { salt, iterations ->
            assertContentEquals(with.salt, salt)
            assertEquals(with.iterations, iterations)
            with
        }.readBytes()

    @Test fun everySizeComesBack() {
        listOf(0, 1, chunk - 1, chunk, chunk + 1, 3 * chunk, 3 * chunk + 5).forEach { size ->
            val data = Random(size).nextBytes(size)
            assertContentEquals(data, open(seal(data)), "size $size")
        }
    }

    @Test fun theSameDataNeverLooksTheSame() {
        val data = ByteArray(1000)
        val a = seal(data)
        assertFalse(a.contentEquals(seal(data)))
        assertFalse(a.drop(44).windowed(16).any { it.all { b -> b == 0.toByte() } })
    }

    @Test fun anyChangeIsNoticed() {
        val sealed = seal(Random(1).nextBytes(2 * chunk + 100))
        val header = 44
        val whole = chunk + 16
        // A changed byte in the middle and at the end, a cut at a chunk border and inside one, swapped chunks, extra bytes.
        val broken = listOf(
            sealed.copyOf().also { it[header + whole + 9] = (it[header + whole + 9] + 1).toByte() },
            sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() },
            sealed.copyOf(header + 2 * whole),
            sealed.copyOf(sealed.size - 1),
            sealed.copyOf(header) + sealed.copyOfRange(header, header + whole) + sealed.copyOfRange(header, header + whole) +
                sealed.copyOfRange(header + 2 * whole, sealed.size),
            sealed + ByteArray(5),
        )
        broken.forEachIndexed { i, data -> assertFailsWith<IOException>("case $i") { open(data) } }
    }

    @Test fun aWrongPasswordAndACraftedHeaderAreRefused() {
        val sealed = seal(ByteArray(100))
        fun problem(data: ByteArray, password: String = "wrong horse") = assertFailsWith<BackupException> {
            Sealed.reader(ByteArrayInputStream(data)) { salt, n -> Sealed.keyFrom(password, salt, n) }
        }.problem
        assertEquals(BackupProblem.WRONG_PASSWORD, problem(sealed))
        assertEquals(BackupProblem.NEWER_VERSION, problem(sealed.copyOf().also { it[7] = 2 }))
        assertEquals(BackupProblem.UNREADABLE, problem(sealed.copyOf(20)))
        // Two billion rounds would keep a phone busy for an hour.
        assertEquals(BackupProblem.UNREADABLE, problem(sealed.copyOf().also { it[8] = 0x7F }))
    }

    @Test fun accentsWorkHoweverTheyWereTyped() {
        val composed = Sealed.keyFrom("caf\u00E9 \u00E0 9h", ByteArray(16), 1000)
        assertContentEquals(composed.key, Sealed.keyFrom("cafe\u0301 a\u0300 9h", ByteArray(16), 1000).key)
    }

    @Test fun recognisesItsOwnFilesWithoutUsingThemUp() {
        val input = PushbackInputStream(ByteArrayInputStream(seal(ByteArray(3))), 8)
        assertTrue(Sealed.isSealed(input))
        assertEquals('E'.code, input.read())
        listOf("", "EXP", "PK\u0003\u0004 a zip file").forEach {
            assertFalse(Sealed.isSealed(PushbackInputStream(ByteArrayInputStream(it.toByteArray()), 8)))
        }
    }

    @Test fun keysSurviveBeingStored() {
        val again = BackupKey.decode(key.encode())!!
        assertContentEquals(key.key, again.key)
        assertContentEquals(key.salt, again.salt)
        assertEquals(key.iterations, again.iterations)
        listOf(null, "", "a b", "? ? ?").forEach { assertEquals(null, BackupKey.decode(it)) }
    }
}
