package com.pocketcms.integrations.github

import com.pocketcms.domain.repository.AuthenticationProvider
import com.pocketcms.domain.repository.RepositoryProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object GithubNetworkModule {
    // No logging interceptor on purpose: requests and responses carry tokens.
    private fun retrofit(baseUrl: String): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(
            OkHttpClient.Builder()
                .callTimeout(30, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("User-Agent", "PocketCMS")
                            .header("X-GitHub-Api-Version", "2022-11-28")
                            .build(),
                    )
                }
                .build(),
        )
        .addConverterFactory(GithubJson.asConverterFactory("application/json".toMediaType()))
        .build()

    @Provides
    @Singleton
    fun authApi(): GithubAuthApi = retrofit("https://github.com/").create(GithubAuthApi::class.java)

    @Provides
    @Singleton
    fun api(): GithubApi = retrofit("https://api.github.com/").create(GithubApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class GithubBindingsModule {
    @Binds
    abstract fun authentication(impl: GithubAuthenticationProvider): AuthenticationProvider

    @Binds
    abstract fun repositories(impl: GitHubRepositoryProvider): RepositoryProvider
}
