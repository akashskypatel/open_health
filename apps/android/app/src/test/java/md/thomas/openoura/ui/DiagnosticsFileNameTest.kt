package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The diagnostics export file name (redesign 49) must be stamped and sortable. */
class DiagnosticsFileNameTest {

    @Test
    fun `the export name embeds a sortable timestamp`() {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
        assertEquals(
            "openoura-diagnostics-19700101-000000.txt",
            diagnosticsFileName(Date(0L), fmt),
        )
    }
}
