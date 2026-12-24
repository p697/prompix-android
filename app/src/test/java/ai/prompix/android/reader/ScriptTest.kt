package ai.prompix.android.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptTest {
    @Test fun theProseDecidesNotASingleTerm() {
        assertEquals(Script.Latin, Script.of(""))
        assertEquals(Script.Latin, Script.of("A quiet harbour at dawn, called 港 by the people who live around it"))
        assertEquals(Script.Han, Script.of("清晨安静的港口，35mm film，柔和的光"))
        assertEquals(Script.Han, Script.of("静かな港の朝"))
        assertEquals(Script.Hangul, Script.of("새벽의 조용한 항구"))
    }
}
