package com.mobilehost.app.di

import android.content.Context
import androidx.room.Room
import com.mobilehost.app.core.database.AppDatabase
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
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "mobilehost-meta.db")
            // Version 1 is the baseline schema; real migrations are added
            // with each schema change — destructive migration is never used
            // on user metadata in production builds.
            .build()

    @Provides
    fun provideProjectDao(db: AppDatabase) = db.projectDao()

    @Provides
    fun provideDomainDao(db: AppDatabase) = db.domainDao()

    @Provides
    fun provideRuntimeInstallDao(db: AppDatabase) = db.runtimeInstallDao()

    @Provides
    fun provideGatewayDao(db: AppDatabase) = db.gatewayDao()

    @Provides
    fun provideBackupDao(db: AppDatabase) = db.backupDao()

    @Provides
    fun provideAuditDao(db: AppDatabase) = db.auditDao()

    @Provides
    fun provideMetricDao(db: AppDatabase) = db.metricDao()

    @Provides
    fun provideDatabaseRecordDao(db: AppDatabase) = db.databaseRecordDao()

    @Provides
    fun provideSettingsDao(db: AppDatabase) = db.settingsDao()
}
