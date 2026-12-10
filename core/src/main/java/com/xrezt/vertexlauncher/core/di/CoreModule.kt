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
        isLenient = true
        encodeDefaults = true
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
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VertexDatabase =
        Room.databaseBuilder(context, VertexDatabase::class.java, "vertex_launcher.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideInstanceDao(db: VertexDatabase): InstanceDao = db.instanceDao()

    @Provides
    fun provideServerDao(db: VertexDatabase): ServerDao = db.serverDao()
}
