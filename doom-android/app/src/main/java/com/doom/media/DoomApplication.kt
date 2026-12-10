package com.doom.media

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.doom.media.data.db.DoomDatabase
import com.doom.media.data.storage.DoomPreferencesRepository
import com.doom.media.data.storage.FileOperationsManager
import com.doom.media.data.storage.MediaDiscoveryRepository
import com.doom.media.data.storage.ThumbnailEngine
import com.doom.media.data.storage.TrashExpiryWorker
import com.doom.media.playback.PlaybackCoordinator
import com.doom.media.security.VaultManager
import java.util.concurrent.TimeUnit

class DoomApplication : Application() {

    lateinit var database: DoomDatabase
        private set
    lateinit var preferencesRepository: DoomPreferencesRepository
        private set
    lateinit var mediaRepository: MediaDiscoveryRepository
        private set
    lateinit var thumbnailEngine: ThumbnailEngine
        private set
    lateinit var fileOperationsManager: FileOperationsManager
        private set
    lateinit var vaultManager: VaultManager
        private set
    lateinit var playbackCoordinator: PlaybackCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        database = DoomDatabase.getInstance(this)
        val dao = database.doomDao()
        preferencesRepository = DoomPreferencesRepository(dao)
        mediaRepository = MediaDiscoveryRepository(this, dao)
        thumbnailEngine = ThumbnailEngine(this)
        fileOperationsManager = FileOperationsManager(this, dao)
        vaultManager = VaultManager(this).apply { lockVault() } // Always locked on cold process start
        playbackCoordinator = PlaybackCoordinator(this, dao, thumbnailEngine)

        scheduleTrashCleanup()
    }

    private fun scheduleTrashCleanup() {
        val request = PeriodicWorkRequestBuilder<TrashExpiryWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "doom_trash_expiry_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
