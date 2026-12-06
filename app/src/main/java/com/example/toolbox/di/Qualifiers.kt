package com.example.toolbox.di

import javax.inject.Qualifier

/** Marks the application wide [kotlinx.coroutines.CoroutineScope] used by the job queue. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** Marks the directory the engines write to before the file is published to MediaStore. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class CacheRoot
