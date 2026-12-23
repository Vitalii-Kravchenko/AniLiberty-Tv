package com.anilibertytv.box.core.database

import android.content.Context
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.util.BoxClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): ProgressDatabase = ProgressDatabase.create(context)

    @Provides
    @Singleton
    fun progress(@ApplicationContext context: Context, db: ProgressDatabase, session: SessionRepository): ProgressRepository =
        ProgressRepository(db.timecodes(), BoxClock(context), session.viewer)

    @Provides
    @Singleton
    fun uiPrefs(@ApplicationContext context: Context): UiPrefs = UiPrefs(context)
}
