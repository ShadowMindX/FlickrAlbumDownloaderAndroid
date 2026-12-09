package com.flickr.downloader

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val photoId = inputData.getString(KEY_PHOTO_ID)
            ?: return@withContext failure("Missing photo ID")

        val title = inputData.getString(KEY_TITLE).orEmpty()
        val quality = inputData.getString(KEY_QUALITY) ?: "Auto"

        var galleryUri: android.net.Uri? = null

        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@withContext failure("Android 10 or newer is required.")
            }

            setProgress(progressData(-1, 0L, 0L, "Preparing"))

            val sizes = FlickrApi.fetchPhotoSizes(photoId)
                .filter { it.url.isNotBlank() && it.width > 0 && it.height > 0 }

            if (sizes.isEmpty()) {
                return@withContext failure("Flickr did not provide valid image sizes.")
            }

            val largest = sizes.maxByOrNull {
                it.width.toLong() * it.height.toLong()
            } ?: return@withContext failure("No downloadable size found.")

            val original = sizes.firstOrNull {
                it.label.equals("Original", ignoreCase = true)
            }

            val requestedEdge = when (quality.trim().lowercase()) {
                "4k" -> 3840
                "4096" -> 4096
                "5k" -> 5120
                "6k" -> 6144
                "2048" -> 2048
                "1600" -> 1600
                "1024" -> 1024
                else -> 0
            }

            val best = when (quality.trim().lowercase()) {
                "auto" -> largest
                "original" -> original ?: largest
                else -> {
                    if (requestedEdge == 0) largest
                    else sizes
                        .filter { maxOf(it.width, it.height) >= requestedEdge }
                        .minWithOrNull(
                            compareBy<FlickrPhotoSize> {
                                maxOf(it.width, it.height)
                            }.thenBy {
                                it.width.toLong() * it.height.toLong()
                            }
                        ) ?: largest
                }
            }

            val extension = URL(best.url).path
                .substringAfterLast('.', "jpg")
                .lowercase()
                .let {
                    if (it in listOf("jpg", "jpeg", "png", "webp", "gif")) it
                    else "jpg"
                }

            val mime = when (extension) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }

            val safeTitle = title
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .trim('_')
                .take(45)
                .ifBlank { "Flickr_$photoId" }

            val fileName = "${safeTitle}_${photoId}.$extension"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Flickr Studio")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val resolver = applicationContext.contentResolver
            galleryUri = resolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IllegalStateException("Could not create gallery file.")

            val connection = URL(best.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
            )

            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    val message = "Download HTTP error: $status"
                    if (status == 408 || status == 429 ||
                        status == 500 || status == 502 ||
                        status == 503 || status == 504
                    ) throw RetryableFlickrException(message)
                    throw IllegalStateException(message)
                }

                val totalBytes = connection.contentLengthLong
                val output = resolver.openOutputStream(galleryUri!!, "w")
                    ?: throw IllegalStateException("Could not open gallery output.")

                connection.inputStream.use { input ->
                    output.use { target ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastReported = -1

                        while (true) {
                            currentCoroutineContext().ensureActive()

                            val count = input.read(buffer)
                            if (count < 0) break

                            target.write(buffer, 0, count)
                            downloaded += count

                            val percent = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes)
                                    .toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }

                            if (percent != lastReported) {
                                setProgress(
                                    progressData(
                                        percent,
                                        downloaded,
                                        totalBytes,
                                        "Downloading"
                                    )
                                )
                                lastReported = percent
                            }
                        }

                        target.flush()
                    }
                }
            } finally {
                connection.disconnect()
            }

            currentCoroutineContext().ensureActive()

            val completed = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(galleryUri!!, completed, null, null)

            setProgress(
                progressData(
                    100,
                    0L,
                    0L,
                    "Completed"
                )
            )

            Result.success(
                Data.Builder()
                    .putString(KEY_PHOTO_ID, photoId)
                    .putString(KEY_FILE_NAME, fileName)
                    .putString(KEY_STATUS, "Completed")
                    .putInt(KEY_WIDTH, best.width)
                    .putInt(KEY_HEIGHT, best.height)
                    .putString(KEY_SIZE_LABEL, best.label)
                    .build()
            )

        } catch (cancelled: CancellationException) {
            galleryUri?.let {
                applicationContext.contentResolver.delete(it, null, null)
            }
            throw cancelled

        } catch (error: Exception) {
            galleryUri?.let {
                applicationContext.contentResolver.delete(it, null, null)
            }

            if (isRetryable(error)) {
                if (runAttemptCount < MAX_RETRY_COUNT) {
                    setProgress(
                        progressData(
                            -1, 0L, 0L,
                            "Retrying (${runAttemptCount + 1}/$MAX_RETRY_COUNT)"
                        )
                    )
                    return@withContext Result.retry()
                }

                return@withContext failure(
                    "Temporary network error. Retry limit reached: " +
                        (error.message ?: "Unknown network error")
                )
            }

            failure(error.message ?: "Unknown download error")
        }
    }

    private fun isRetryable(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is RetryableFlickrException ||
                current is IOException
            ) return true
            current = current.cause
        }
        return false
    }

    private fun failure(message: String): Result {
        return Result.failure(
            Data.Builder()
                .putString(KEY_ERROR, message)
                .putString(KEY_STATUS, "Failed")
                .build()
        )
    }

    private fun progressData(
        percent: Int,
        downloaded: Long,
        total: Long,
        status: String
    ): Data {
        return Data.Builder()
            .putInt(KEY_PROGRESS, percent)
            .putLong(KEY_DOWNLOADED_BYTES, downloaded)
            .putLong(KEY_TOTAL_BYTES, total)
            .putString(KEY_STATUS, status)
            .build()
    }

    companion object {
        private const val MAX_RETRY_COUNT = 4

        const val KEY_PHOTO_ID = "photo_id"
        const val KEY_TITLE = "photo_title"
        const val KEY_QUALITY = "quality"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_ERROR = "error"
        const val KEY_STATUS = "status"
        const val KEY_PROGRESS = "progress"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_SIZE_LABEL = "size_label"
    }
}

object FlickrDownloadManager {

    fun enqueue(
        context: Context,
        photoId: String,
        title: String,
        quality: String
    ) {
        require(photoId.isNotBlank()) { "Photo ID cannot be blank." }

        val input = Data.Builder()
            .putString(DownloadWorker.KEY_PHOTO_ID, photoId)
            .putString(DownloadWorker.KEY_TITLE, title)
            .putString(DownloadWorker.KEY_QUALITY, quality)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(input)
            .addTag(TAG_ALL_DOWNLOADS)
            .addTag("$TAG_PHOTO_PREFIX$photoId")
            .addTag("$TAG_TITLE_PREFIX${android.net.Uri.encode(title)}")
            .addTag("$TAG_QUALITY_PREFIX${android.net.Uri.encode(quality)}")
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                20,
                TimeUnit.SECONDS
            )
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                "$TAG_PHOTO_PREFIX$photoId",
                ExistingWorkPolicy.KEEP,
                request
            )
    }

    const val TAG_ALL_DOWNLOADS = "flickr_all_downloads"
    const val TAG_PHOTO_PREFIX = "flickr_photo_"
    const val TAG_TITLE_PREFIX = "flickr_title_"
    const val TAG_QUALITY_PREFIX = "flickr_quality_"
}
