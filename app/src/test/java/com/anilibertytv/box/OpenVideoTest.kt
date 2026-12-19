package com.anilibertytv.box

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.home.openVideo
import com.anilibertytv.shared.model.VideoDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Жалоба с приставки: YouTube открывался на своей главной, а не на ролике. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OpenVideoTest {
    @Test fun opensWatchLinkInYoutubeForTv() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(openVideo(app, VideoDto(id = 1, videoId = "1RH8aJwvjv0")))
        val i = shadowOf(app).nextStartedActivity
        assertEquals("com.google.android.youtube.tv", i.`package`)
        assertEquals("https://www.youtube.com/watch?v=1RH8aJwvjv0", i.dataString)
    }
}
