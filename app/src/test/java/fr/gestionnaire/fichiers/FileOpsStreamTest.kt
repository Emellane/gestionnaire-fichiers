package fr.gestionnaire.fichiers

import fr.gestionnaire.fichiers.core.FileOps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Copie de flux partagée (FileOps.copyStream) : intégrité, gros volumes, flux laissés ouverts. */
class FileOpsStreamTest {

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
