package ai.prompix.android

import android.app.Application
import ai.prompix.android.data.PrompixRepository
import ai.prompix.android.widget.DailyIssueWidget

open class PrompixApplication : Application() {
    val repository by lazy { PrompixRepository(this) { DailyIssueWidget.invalidate(this) } }
}
