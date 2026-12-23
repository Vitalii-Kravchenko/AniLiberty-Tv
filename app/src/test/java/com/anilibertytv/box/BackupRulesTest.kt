package com.anilibertytv.box

import android.content.Context
import android.content.res.XmlResourceParser
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Резервная копия Android не увозит вход в аккаунт, список серий на диске и журнал. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BackupRulesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Исключённые пути по разделам файла правил. */
    private fun excluded(xml: XmlResourceParser): Map<String, Set<String>> {
        val out = mutableMapOf<String, MutableSet<String>>()
        var section = ""
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType != XmlPullParser.START_TAG) continue
            if (xml.name == "exclude") {
                assertEquals("file", xml.getAttributeValue(null, "domain"))
                out.getValue(section) += xml.getAttributeValue(null, "path")
            } else if (xml.name != "data-extraction-rules") {
                section = xml.name
                out[section] = mutableSetOf()
            }
        }
        return out
    }

    @Test fun accountIsNotBackedUp() {
        val account = context.preferencesDataStoreFile("account").relativeTo(context.filesDir).path
        val expected = setOf(account, "prefetch/", "diag/")
        assertEquals(
            mapOf("cloud-backup" to expected, "device-transfer" to expected),
            excluded(context.resources.getXml(R.xml.data_extraction_rules)),
        )
        assertEquals(mapOf("full-backup-content" to expected), excluded(context.resources.getXml(R.xml.backup_rules)))
    }

    /** Флаг сборки для эмуляторов CI (без рекламы и окна обновления) в обычной сборке выключен. */
    @Test fun emulatorFlagIsOffInRealBuilds() = assertFalse(BuildConfig.EMULATOR)

    /** Незашифрованный HTTP разрешён только там же: он нужен серверу проверки аккаунта. */
    @Test fun cleartextIsOffInRealBuilds() =
        assertEquals(0, context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
}
