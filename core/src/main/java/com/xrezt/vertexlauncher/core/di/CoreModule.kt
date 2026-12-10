package com.xrezt.vertexlauncher.core.di

import android.content.Context
import androidx.room.Room
import com.xrezt.vertexlauncher.core.db.InstanceDao
import com.xrezt.vertexlauncher.core.db.ServerDao
import com.xrezt.vertexlauncher.core.db.VertexDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        prettyPrint = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "VertexLauncher/1.0 (Android; +https://github.com/Xrezt-Hub/Vertex-Launcher)")
                .build()
            chain.proceed(request)
        }
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VertexDatabase =
        Room.databaseBuilder(
            context,
            VertexDatabase::class.java,
            "vertex_launcher.db"
        )
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun provideInstanceDao(db: VertexDatabase): InstanceDao = db.instanceDao()

    @Provides
    @Singleton
    fun provideServerDao(db: VertexDatabase): ServerDao = db.serverDao()
}
