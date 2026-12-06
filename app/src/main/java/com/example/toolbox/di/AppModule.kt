package com.example.toolbox.di

import android.content.Context
import com.example.toolbox.data.engine.RoutingVideoProcessor
import com.example.toolbox.data.repository.DefaultJobRepository
import com.example.toolbox.data.storage.MediaProbe
import com.example.toolbox.domain.engine.MediaAnalyzer
import com.example.toolbox.domain.engine.VideoProcessor
import com.example.toolbox.domain.repository.JobRepository
import com.example.toolbox.domain.repository.ProcessingStarter
import com.example.toolbox.service.AndroidProcessingStarter
import dagger.Module
import dagger.Provides
import dagger.Binds
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** Everything that has exactly one implementation is bound here. */
@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds
    @Singleton
    abstract fun bindJobRepository(impl: DefaultJobRepository): JobRepository

    @Binds
    @Singleton
    abstract fun bindMediaAnalyzer(impl: MediaProbe): MediaAnalyzer

    @Binds
    @Singleton
    abstract fun bindVideoProcessor(impl: RoutingVideoProcessor): VideoProcessor
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Lives as long as the process: the queue and the notification observe it. */
    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @Singleton
    fun provideProcessingStarter(@ApplicationContext context: Context): ProcessingStarter =
        AndroidProcessingStarter(context)
}
