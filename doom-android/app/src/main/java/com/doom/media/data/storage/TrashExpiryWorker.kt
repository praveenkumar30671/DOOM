package com.doom.media.data.storage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.doom.media.data.db.DoomDatabase

/**
 * Periodically removes Trash records whose 30-day retention period has expired.
 */
class TrashExpiryWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val dao = DoomDatabase.getInstance(applicationContext).doomDao()
            val ops = FileOperationsManager(applicationContext, dao)
            ops.purgeExpiredTrash()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
