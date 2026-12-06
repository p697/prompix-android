package ai.prompix.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkAnchorTest {
    @Test fun linkOrSheetCannotBorrowTheArtworkBehindIt() {
        val anchor = ArtworkAnchor()
        assertFalse(anchor.matches("gallery", "work"))
        anchor.open("gallery", "work") {
            assertTrue(anchor.matches("gallery", "work"))
            assertFalse(anchor.matches("reader", "work"))
            assertFalse(anchor.matches("gallery", "other"))
        }
        assertFalse(anchor.matches("gallery", "work"))
    }
}
