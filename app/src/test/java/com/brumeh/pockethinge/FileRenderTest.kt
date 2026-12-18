package com.brumeh.pockethinge

import com.brumeh.pockethinge.companion.FileKind
import com.brumeh.pockethinge.panel.FileRender
import org.junit.Assert.assertEquals
import org.junit.Test

class FileRenderTest {
    @Test fun kinds() {
        assertEquals(FileKind.PDF, FileKind.of("application/pdf"))
        assertEquals(FileKind.IMAGE, FileKind.of("image/png"))
        assertEquals(FileKind.TEXT, FileKind.of("text/plain"))
        assertEquals(FileKind.OTHER, FileKind.of("application/zip"))
        assertEquals(FileKind.OTHER, FileKind.of(""))
    }

    @Test fun sampleKeepsAtLeastTheWidth() {
        assertEquals(1, FileRender.sampleFor(900, 928))
        assertEquals(1, FileRender.sampleFor(1800, 928))
        assertEquals(2, FileRender.sampleFor(1856, 928))
        assertEquals(4, FileRender.sampleFor(4000, 928))
        assertEquals(1, FileRender.sampleFor(4000, 0))
    }
}
