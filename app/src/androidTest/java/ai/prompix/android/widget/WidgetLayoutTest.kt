package ai.prompix.android.widget

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.prompix.android.R
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetLayoutTest {
    @Test fun remoteViewsInflateAtBothSizesAndWithoutACache() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context: Context = instrumentation.targetContext
        val day = LocalDate.parse("2026-03-01")
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val image = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
        bitmap.recycle()
        val works = listOf("one", "two").map { id ->
            WidgetWork(id, null, "Example " + id, "https://prompix.ai/prompts/" + id, image)
        }
        val issue = WidgetIssue(day.toString(), "Studio study", "en", 0L, works)
        instrumentation.runOnMainSync {
            fun layout(data: WidgetIssue?, wide: Boolean) = DailyIssueWidget.layout(context, data, wide, day).apply(context, FrameLayout(context))
            val compact = layout(issue, false)
            assertEquals("Studio study", compact.findViewById<TextView>(R.id.widget_title).text.toString())
            assertEquals("Example one", compact.findViewById<View>(R.id.widget_work_one).contentDescription)
            assertEquals(View.GONE, compact.findViewById<View>(R.id.widget_work_two).visibility)
            val wide = layout(issue, true)
            assertEquals(View.VISIBLE, wide.findViewById<View>(R.id.widget_work_two).visibility)
            val empty = layout(null, false)
            assertEquals(View.VISIBLE, empty.findViewById<View>(R.id.widget_brand).visibility)
            assertEquals(View.GONE, empty.findViewById<View>(R.id.widget_work_one).visibility)
        }
    }
}
