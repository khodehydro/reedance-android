package com.hydro.reedance.install

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.CancellationException

/** Persistent restart-from-zero work: never resumes an unauthenticated partial file. */
class PackInstallWorker(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val installer = PackInstaller(applicationContext)
        val progress: suspend (String, Long, Long) -> Unit = { phase, bytes, totalBytes ->
            setProgress(workDataOf("phase" to phase, "bytes" to bytes, "totalBytes" to totalBytes))
        }
        val bundled = inputData.getString("bundledSong")
        // The catalog record's access, null when it had none (then the install is refused, PREMIUM_ACCESS §4.2).
        val catalogAccess = inputData.getString("catalogAccess")
        val lesson = if(bundled != null) installer.installBundled(bundled, catalogAccess, progress)
            else installer.install(inputData.getString("songId") ?: error("Missing song identity"), catalogAccess, progress)
        Result.success(workDataOf("songId" to lesson.get("songId").asString))
    } catch(cancelled: CancellationException) { throw cancelled } catch(error: Exception) { Result.failure(workDataOf("error" to (error.message ?: "Download failed").take(1000))) }
}
