package com.anilibertytv.box.core.account

import android.content.Context
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.util.networkBack
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.mirror.MirrorManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import javax.inject.Singleton

/** Аккаунт (PLAN §7): токен, сессия, избранное и коллекции, синхронизация прогресса. */
@Module
@InstallIn(SingletonComponent::class)
object AccountModule {
    @Provides @Singleton
    fun store(@ApplicationContext context: Context): AccountStore = AccountStore(context)

    @Provides @Singleton
    fun tokens(store: AccountStore): TokenHolder = TokenHolder(store)

    @Provides @Singleton
    fun accountApi(client: HttpClient, mirrors: MirrorManager, tokens: TokenHolder): AccountApi =
        AccountApi(client, mirrors, tokens)

    @Provides @Singleton
    fun session(tokens: TokenHolder, store: AccountStore, api: AccountApi): SessionRepository =
        SessionRepository(tokens, store, api)

    @Provides @Singleton
    fun library(@ApplicationContext context: Context, api: AccountApi, session: SessionRepository, disk: DiskCache): LibraryRepository =
        LibraryRepository(api, session, disk, networkBack(context))

    @Provides @Singleton
    fun sync(
        @ApplicationContext context: Context,
        progress: ProgressRepository,
        db: ProgressDatabase,
        api: AccountApi,
        content: AniLibertyApi,
        session: SessionRepository,
    ): SyncRepository = SyncRepository(context, progress, db.pending(), api, content, session)
}
