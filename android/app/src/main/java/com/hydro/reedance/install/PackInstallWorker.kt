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
        // MEDIA_OFFLOAD_ANDROID_FA.md §7.2: the removed audio of an installed song, from the same pack.
        val restore = inputData.getString("restoreSong")
        val lesson = when {
            restore != null -> installer.restoreMedia(restore, catalogAccess, progress)
            bundled != null -> installer.installBundled(bundled, catalogAccess, progress)
            else -> installer.install(inputData.getString("songId") ?: error("Missing song identity"), catalogAccess, progress)
        }
        Result.success(workDataOf("songId" to lesson.get("songId").asString))
    } catch(cancelled: CancellationException) { throw cancelled } catch(error: MediaRestoreException) {
        Result.failure(workDataOf("error" to mediaRestoreMessage(error)))
    } catch(error: Exception) { Result.failure(workDataOf("error" to (error.message ?: "Download failed").take(1000))) }
}

/** The one line a failed media restore shows (§7.4). */
internal fun mediaRestoreMessage(error: MediaRestoreException): String = when(error.reason) {
    MediaRestoreException.Reason.MISMATCH -> "این بسته با نسخهٔ نصب‌شده نمی‌خونه. بعداً دوباره امتحان کن. / This pack does not match the installed version. Try again later."
    MediaRestoreException.Reason.NO_SPACE -> "فضای خالی گوشی کافی نیست (${com.hydro.reedance.domain.formatBytes(error.neededBytes, fa = true)} لازمه). / " +
        "Not enough free space (${com.hydro.reedance.domain.formatBytes(error.neededBytes, fa = false)} needed)."
}
