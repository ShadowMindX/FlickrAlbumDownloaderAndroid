package com.flickr.downloader

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.net.URLEncoder
import java.net.URLDecoder

data class FlickrAlbumInfo(
    val title: String,
    val photoCount: Int,
    val coverUrl: String?,
    val photosetId: String,
    val ownerId: String
)

data class FlickrPhotoSize(
    val label: String,
    val url: String,
    val width: Int,
    val height: Int
)

data class FlickrPhoto(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val sizes: List<FlickrPhotoSize>
)

class RetryableFlickrException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

object FlickrApi {

    private const val API_ENDPOINT =
        "https://www.flickr.com/services/rest/"

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"

    private val apiKeyPatterns = listOf(
        Regex("""\.flickr\.api\.site_key\s*=\s*"([^"]+)""""),
        Regex(""""site_key"\s*:\s*"([^"]+)""""),
        Regex(""""api_key"\s*:\s*"([^"]+)"""")
    )

    private data class AlbumReference(
        val userToken: String,
        val photosetId: String
    )

    fun analyzeAlbum(albumUrl: String): FlickrAlbumInfo {
        val reference = parseAlbumUrl(albumUrl)
        val apiKey = fetchPublicApiKey()
        val ownerId = resolveUserId(apiKey, reference.userToken)

        val response = apiRequest(
            apiKey,
            "flickr.photosets.getInfo",
            mapOf(
                "photoset_id" to reference.photosetId,
                "user_id" to ownerId
            )
        )

        val photoset = response.getJSONObject("photoset")

        val titleValue = photoset.opt("title")
        val title = when (titleValue) {
            is JSONObject -> titleValue.optString("_content")
            else -> titleValue?.toString().orEmpty()
        }.ifBlank { reference.photosetId }

        val count = photoset.optString("count_photos")
            .ifBlank { photoset.optString("photos", "0") }
            .toIntOrNull() ?: 0

        val photoId = photoset.optString("primary")
            .ifBlank { photoset.optString("primary_photo_id") }

        val secret = photoset.optString("secret")
            .ifBlank { photoset.optString("primary_photo_secret") }

        val server = photoset.optString("server")
            .ifBlank { photoset.optString("primary_photo_server") }

        val cover = if (
            photoId.isNotBlank() &&
            secret.isNotBlank() &&
            server.isNotBlank()
        ) {
            "https://live.staticflickr.com/$server/${photoId}_${secret}_q.jpg"
        } else {
            null
        }

        return FlickrAlbumInfo(
            title = title,
            photoCount = count,
            coverUrl = cover,
            photosetId = reference.photosetId,
            ownerId = ownerId
        )
    }

    fun fetchAlbumPhotos(album: FlickrAlbumInfo): List<FlickrPhoto> {
        val apiKey = fetchPublicApiKey()
        val result = mutableListOf<FlickrPhoto>()

        val extras = "media,o_dims,url_sq,url_t,url_s,url_q,url_m,url_n,url_z,url_c,url_l,url_h,url_k,url_o"

        val firstResponse = apiRequest(
            apiKey,
            "flickr.photosets.getPhotos",
            mapOf(
                "photoset_id" to album.photosetId,
                "user_id" to album.ownerId,
                "page" to "1",
                "per_page" to "500",
                "media" to "photos",
                "extras" to extras
            )
        )

        val firstSet = firstResponse.getJSONObject("photoset")
        val totalPages = firstSet.optInt("pages", 1).coerceAtLeast(1)

        fun readPage(photoSet: JSONObject) {
            val photos = photoSet.optJSONArray("photo") ?: return

            for (index in 0 until photos.length()) {
                val item = photos.optJSONObject(index) ?: continue

                val id = item.optString("id")
                if (id.isBlank()) continue

                val secret = item.optString("secret")
                val server = item.optString("server")

                val candidates = listOf(
                    "Original" to "o",
                    "4K" to "k",
                    "2048" to "h",
                    "Large" to "l",
                    "Medium 800" to "c",
                    "Medium 640" to "z",
                    "Medium" to "m",
                    "Small" to "n",
                    "Thumbnail" to "q"
                )

                val sizes = candidates.mapNotNull { (label, suffix) ->
                    val url = item.optString("url_$suffix")
                    if (url.isBlank()) return@mapNotNull null

                    FlickrPhotoSize(
                        label = label,
                        url = url,
                        width = item.optInt("width_$suffix", 0),
                        height = item.optInt("height_$suffix", 0)
                    )
                }

                val fallbackThumbnail = if (
                    server.isNotBlank() && secret.isNotBlank()
                ) {
                    "https://live.staticflickr.com/${server}/${id}_${secret}_q.jpg"
                } else {
                    null
                }

                val thumbnail = item.optString("url_q")
                    .ifBlank { item.optString("url_t") }
                    .ifBlank { item.optString("url_s") }
                    .ifBlank { fallbackThumbnail.orEmpty() }
                    .ifBlank { null }

                result.add(
                    FlickrPhoto(
                        id = id,
                        title = item.optString("title")
                            .ifBlank { "Photo $id" },
                        thumbnailUrl = thumbnail,
                        sizes = sizes
                    )
                )
            }
        }

        readPage(firstSet)

        for (page in 2..totalPages) {
            val response = apiRequest(
                apiKey,
                "flickr.photosets.getPhotos",
                mapOf(
                    "photoset_id" to album.photosetId,
                    "user_id" to album.ownerId,
                    "page" to page.toString(),
                    "per_page" to "500",
                    "media" to "photos",
                    "extras" to extras
                )
            )

            readPage(response.getJSONObject("photoset"))
        }

        return result
    }

    fun fetchPhotoSizes(photoId: String): List<FlickrPhotoSize> {
        val apiKey = fetchPublicApiKey()

        val response = apiRequest(
            apiKey,
            "flickr.photos.getSizes",
            mapOf("photo_id" to photoId)
        )

        val sizesArray = response
            .getJSONObject("sizes")
            .optJSONArray("size")
            ?: return emptyList()

        val result = mutableListOf<FlickrPhotoSize>()

        for (index in 0 until sizesArray.length()) {
            val item = sizesArray.optJSONObject(index) ?: continue
            val source = item.optString("source")
            val width = item.optInt("width", 0)
            val height = item.optInt("height", 0)
            val label = item.optString("label")

            if (source.isBlank() || width <= 0 || height <= 0) continue

            result.add(
                FlickrPhotoSize(
                    label = label.ifBlank { "${width}x${height}" },
                    url = source,
                    width = width,
                    height = height
                )
            )
        }

        return result
    }

    private fun parseAlbumUrl(value: String): AlbumReference {
        val normalized = value.trim().let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://$it"
        }

        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid URL.")
        }

        val host = uri.host?.lowercase().orEmpty()
        if (host != "flickr.com" && host != "www.flickr.com") {
            throw IllegalArgumentException("This is not a Flickr URL.")
        }

        val path = URLDecoder.decode(uri.rawPath ?: "", "UTF-8")
        val match = Regex(
            """/photos/([^/]+)/(?:albums|sets)/(\d+)"""
        ).find(path) ?: throw IllegalArgumentException(
            "Album ID was not found in this URL."
        )

        return AlbumReference(
            userToken = match.groupValues[1],
            photosetId = match.groupValues[2]
        )
    }

    private fun hasRetryableCause(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is RetryableFlickrException ||
                current is java.io.IOException
            ) return true
            current = current.cause
        }
        return false
    }

    private fun fetchPublicApiKey(): String {
        val pages = listOf(
            "https://www.flickr.com/explore",
            "https://www.flickr.com/photos",
            "https://www.flickr.com/search/",
            "https://www.flickr.com/services/api/"
        )

        var retryableError: Exception? = null

        for (pageUrl in pages) {
            try {
                val html = httpGet(pageUrl)
                for (pattern in apiKeyPatterns) {
                    val match = pattern.find(html)
                    if (match != null) return match.groupValues[1]
                }
            } catch (error: Exception) {
                if (hasRetryableCause(error)) {
                    retryableError = error
                }
            }
        }

        if (retryableError != null) {
            throw RetryableFlickrException(
                "Temporary network error while retrieving Flickr API key.",
                retryableError
            )
        }

        throw IllegalStateException(
            "Could not retrieve Flickr API key. Please try again later."
        )
    }

    private fun resolveUserId(apiKey: String, userToken: String): String {
        if (Regex("""\d+@N\d+""", RegexOption.IGNORE_CASE)
                .matches(userToken)
        ) {
            return userToken
        }

        val encoded = URLEncoder.encode(userToken.trim('/'), "UTF-8")
        val ownerUrl = "https://www.flickr.com/photos/$encoded/"

        val response = apiRequest(
            apiKey,
            "flickr.urls.lookupUser",
            mapOf("url" to ownerUrl)
        )

        return response.getJSONObject("user").getString("id")
    }

    private fun apiRequest(
        apiKey: String,
        method: String,
        params: Map<String, String>
    ): JSONObject {
        val query = linkedMapOf(
            "method" to method,
            "api_key" to apiKey,
            "format" to "json",
            "nojsoncallback" to "1"
        )
        query.putAll(params)

        val payload = try {
            httpPost(API_ENDPOINT, query)
        } catch (error: Exception) {
            throw IllegalStateException(
                "Flickr API method '$method' failed: ${error.message}",
                error
            )
        }
        val json = try {
            JSONObject(payload)
        } catch (_: Exception) {
            throw IllegalStateException("Flickr returned an invalid response.")
        }

        if (json.optString("stat") != "ok") {
            val code = json.optString("code", "unknown")
            val message = json.optString("message", "Unknown Flickr error")
            throw IllegalStateException("Flickr error $code: $message")
        }

        return json
    }

    private fun httpPost(
        address: String,
        params: Map<String, String>
    ): String {
        val body = params.entries.joinToString("&") {
            "${URLEncoder.encode(it.key, "UTF-8")}=" +
                URLEncoder.encode(it.value, "UTF-8")
        }.toByteArray(Charsets.UTF_8)

        var lastError = "Unknown network error"

        for (attempt in 0..3) {
            val connection = URL(address).openConnection() as HttpURLConnection

            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 20000
                connection.readTimeout = 30000
                connection.doOutput = true
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty(
                    "Content-Type",
                    "application/x-www-form-urlencoded; charset=UTF-8"
                )
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Connection", "close")
                connection.setFixedLengthStreamingMode(body.size)

                connection.outputStream.use { it.write(body) }

                val status = connection.responseCode
                val stream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }.orEmpty()

                if (status in 200..299) return response

                lastError = "HTTP $status at ${URL(address).host}${URL(address).path}: " +
                    response.replace(Regex("\\s+"), " ").take(200)

                val temporary = status == 429 ||
                    status == 500 || status == 502 ||
                    status == 503 || status == 504

                if (!temporary || attempt == 3) {
                    if (temporary) throw RetryableFlickrException(lastError)
                    throw IllegalStateException(lastError)
                }
            } finally {
                connection.disconnect()
            }

            Thread.sleep(1500L * (attempt + 1))
        }

        throw IllegalStateException(lastError)
    }
    private fun httpGet(address: String): String {
        var lastError = "Unknown network error"

        for (attempt in 0..3) {
            val connection = URL(address).openConnection() as HttpURLConnection

            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 30000
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty(
                    "Accept",
                    "application/json,text/html,*/*"
                )
                connection.setRequestProperty("Connection", "close")

                val status = connection.responseCode
                val stream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val body = stream?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }.orEmpty()

                if (status in 200..299) {
                    return body
                }

                val serverMessage = body
                    .replace(Regex("\\s+"), " ")
                    .take(240)

                val endpoint = URL(address)
                lastError =
                    "HTTP $status at ${endpoint.host}${endpoint.path}. Server: $serverMessage"

                val temporaryError =
                    status == 429 ||
                    status == 500 ||
                    status == 502 ||
                    status == 503 ||
                    status == 504

                if (!temporaryError || attempt == 3) {
                    if (temporaryError) throw RetryableFlickrException(lastError)
                    throw IllegalStateException(lastError)
                }
            } finally {
                connection.disconnect()
            }

            Thread.sleep(1500L * (attempt + 1))
        }

        throw IllegalStateException(lastError)
    }
}
