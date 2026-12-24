package com.pocketcms

import com.pocketcms.domain.model.GithubAppConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun githubApp() = GithubAppConfig(BuildConfig.GITHUB_CLIENT_ID, BuildConfig.GITHUB_APP_SLUG)
}
