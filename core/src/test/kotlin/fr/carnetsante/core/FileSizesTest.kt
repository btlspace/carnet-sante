package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test

class FileSizesTest {
    @Test fun megabytesHaveOneFrenchDecimal() {
        assertEquals("1,2 Mo", FileSizes.label(1_258_291))
        assertEquals("1,0 Mo", FileSizes.label(1_048_576))
        assertEquals("24,9 Mo", FileSizes.label(26_100_000))
    }

    @Test fun smallFilesAreInKilobytesOrBytes() {
        assertEquals("340 ko", FileSizes.label(348_160))
        assertEquals("1 ko", FileSizes.label(1_024))
        assertEquals("512 o", FileSizes.label(512))
        assertEquals("0 o", FileSizes.label(0))
    }

    @Test fun justUnderAMegabyteReadsAsOneMegabyte() {
        assertEquals("1,0 Mo", FileSizes.label(1_048_000))
    }
}
