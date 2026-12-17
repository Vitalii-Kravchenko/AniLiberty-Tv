package com.anilibertytv.box

import com.anilibertytv.box.core.datastore.SeekPreviewPref
import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.feature.player.SeekPreviewRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekPreviewRuleTest {
    // Xiaomi TV Box S 3rd Gen: 2 ГБ, система видит ~1,9 ГБ
    private val box2gb = 1_900L
    private val box3gb = 2_850L

    @Test fun autoNeedsMoreThan2GbAndFullAnimations() {
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Auto, box2gb, AnimationMode.Full))
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Auto, 2_048L, AnimationMode.Full))
        assertTrue(SeekPreviewRule.enabled(SeekPreviewPref.Auto, box3gb, AnimationMode.Full))
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Auto, box3gb, AnimationMode.Reduced))
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Auto, box3gb, AnimationMode.Off))
        // память неизвестна (0) — не рискуем
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Auto, 0L, AnimationMode.Full))
    }

    @Test fun manualChoiceWins() {
        assertTrue(SeekPreviewRule.enabled(SeekPreviewPref.On, box2gb, AnimationMode.Off))
        assertFalse(SeekPreviewRule.enabled(SeekPreviewPref.Off, 8_000L, AnimationMode.Full))
    }

    @Test fun nearbyPositionsShareFrame() {
        assertEquals(SeekPreviewRule.bucket(640_100), SeekPreviewRule.bucket(641_900))
        assertEquals(640_000L, SeekPreviewRule.bucket(641_999))
        assertEquals(642_000L, SeekPreviewRule.bucket(642_000))
    }
}
