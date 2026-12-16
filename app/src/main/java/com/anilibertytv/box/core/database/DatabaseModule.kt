package com.anilibertytv.box.core.database

import android.content.Context
import com.anilibertytv.box.core.datastore.UiPrefs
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
    fun progress(db: ProgressDatabase): ProgressRepository = ProgressRepository(db.timecodes())

    @Provides
    @Singleton
    fun uiPrefs(@ApplicationContext context: Context): UiPrefs = UiPrefs(context)
}
