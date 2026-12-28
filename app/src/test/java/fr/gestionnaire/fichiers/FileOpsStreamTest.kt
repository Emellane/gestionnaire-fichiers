package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.FileOps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Copie de flux partagée (FileOps.copyStream) : intégrité, gros volumes, flux laissés ouverts. */
class FileOpsStreamTest {

    /** Flux qui renvoie 0 une première fois (lecture sans donnée) avant de livrer son contenu. */
    private class ZeroThenDataInput(private val data: ByteArray) : InputStream() {
        private var pos = 0
        private var zeroReturned = false

        override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!zeroReturned) {
                zeroReturned = true
                return 0
            }
            if (pos >= data.size) return -1
            val n = minOf(len, data.size - pos, 7)
            System.arraycopy(data, pos, b, off, n)
            pos += n
            return n
        }
    }

    private class TrackingInput(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
        override fun close() {
            closed = true
            super.close()
        }
    }

    private class TrackingOutput : ByteArrayOutputStream() {
        var closed = false
        override fun close() {
            closed = true
            super.close()
        }
    }

    @Test
    fun copyStreamCopiesLargeContentExactly() {
        val size = 300_000
        val source = ByteArray(size) { (it % 251).toByte() }
        val input = TrackingInput(source)
        val output = TrackingOutput()

        FileOps.copyStream(input, output)

        assertArrayEquals(source, output.toByteArray())
        assertEquals(size, output.size())
        assertFalse("L'entrée ne doit pas être fermée par copyStream", input.closed)
        assertFalse("La sortie ne doit pas être fermée par copyStream", output.closed)
    }

    @Test
    fun copyStreamTreatsOnlyNegativeReadAsEndOfStream() {
        val source = "données après une lecture nulle".toByteArray()
        val output = TrackingOutput()

        FileOps.copyStream(ZeroThenDataInput(source), output)

        assertArrayEquals(source, output.toByteArray())
    }

    @Test
    fun copyStreamHandlesEmptyInput() {
        val input = TrackingInput(ByteArray(0))
        val output = TrackingOutput()

        FileOps.copyStream(input, output)

        assertEquals(0, output.size())
        assertArrayEquals(ByteArray(0), output.toByteArray())
        assertFalse(input.closed)
        assertFalse(output.closed)
    }

    @Test
    fun copyStreamHandlesBufferBoundaries() {
        // 128 Kio (taille du tampon interne) ± 1 octet, pour vérifier les lectures partielles.
        val block = 128 * 1024
        for (size in listOf(block - 1, block, block + 1, 2 * block + 7)) {
            val source = ByteArray(size) { ((it * 31 + 7) % 253).toByte() }
            val output = TrackingOutput()
            FileOps.copyStream(ByteArrayInputStream(source), output)
            assertTrue("Taille $size", source.contentEquals(output.toByteArray()))
        }
    }
}
