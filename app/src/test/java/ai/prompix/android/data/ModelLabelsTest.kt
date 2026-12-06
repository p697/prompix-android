package ai.prompix.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelLabelsTest {
    @Test fun preservesSourceModelAndVersion() {
        assertEquals("Midjourney v6.1", modelLabel(" Midjourney v6.1 ", "midjourney"))
    }

    @Test fun resolvesOnlyAnExplicitKnownFamilyForPlaceholders() {
        assertEquals("FLUX", modelLabel("图像模型", "flux"))
        assertNull(modelLabel("图像模型", "other"))
        assertNull(modelLabel(" UNSPECIFIED ", "unpublished-family"))
        assertNull(modelLabel("", null))
    }
}
