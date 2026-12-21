package com.example.data.repository

import android.net.Uri
import android.util.Log
import com.example.data.model.Song
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Production-grade safety wrapper and stability system for URL resolution.
 * Prevents application crashes, standardizes malformed URLs, identifies supported
 * platforms, performs high-speed network header checks for direct links, and maps
 * cryptic server errors into action-oriented, human-understandable guidance to the user.
 */
object SafeResolverManager {

    private const val TAG = "SafeResolverManager"

    // High speed HTTP client optimized specifically for rapid pre-validation probes (2 seconds Max timeout)
    private val probeClient: OkHttpClient by lazy {
        try {
            val trustAllCerts = arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                }
            )
            val sslContext = SSLContext.getInstance("SSL")
            sslContext.init(null, trustAllCerts, java.security.SecureRandom())
            OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        } catch (e: Exception) {
            OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }
    }

    sealed class ValidationResult {
        object ValidDirectMedia : ValidationResult()
        object ValidSocialStream : ValidationResult()
        data class Error(val message: String) : ValidationResult()
    }

    /**
     * Standardizes user input, stripping leading/trailing whitespaces, ensuring scheme prefixes,
     * and correcting common typos.
     */
    fun sanitizeUrl(input: String): String {
        var clean = input.trim()
        if (clean.isBlank()) return ""

        // Common copy-paste error correction
        if (clean.startsWith("www.")) {
            clean = "https://$clean"
        } else if (!clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
            // Check if it looks like a domain or path
            if (clean.contains(".") && !clean.contains(" ")) {
                clean = "https://$clean"
            }
        }
        return clean
    }

    /**
     * Pre-evaluates URL structure and platform support without doing heavy remote lookups first.
     * Prevents empty or invalid raw protocols from reaching extraction threads.
     */
    fun preValidateUrl(url: String): ValidationResult {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            return ValidationResult.Error("URL field cannot be empty. Please enter or paste a valid media link.")
        }

        val uri = try {
            Uri.parse(cleanUrl)
        } catch (e: Exception) {
            return ValidationResult.Error("Invalid link format. Please enter a valid URL.")
        }

        val scheme = uri.scheme
        if (scheme == null || (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true))) {
            return ValidationResult.Error("Incorrect system link protocol. Link must start with 'http://' or 'https://'.")
        }

        val host = uri.host ?: ""
        if (host.isBlank() || !host.contains(".")) {
            return ValidationResult.Error("The link does not specify a valid domain host.")
        }

        // 1. Direct Extension check (prioritizes skipping extractors if user pastes direct media files)
        val lowerUrl = cleanUrl.lowercase()
        if (hasDirectMediaExtension(lowerUrl)) {
            return ValidationResult.ValidDirectMedia
        }

        // 2. Platform supported check
        if (isSupportedSocialPlatform(lowerUrl)) {
            return ValidationResult.ValidSocialStream
        }

        // 3. Fallback: Unrecognized domain. User might be pasting a direct stream link from an unlisted host.
        // We warn them but classify it as candidate direct-media for heading probes.
        return ValidationResult.ValidDirectMedia
    }

    /**
     * Checks if URL matches common direct media extensions.
     */
    fun hasDirectMediaExtension(url: String): Boolean {
        val path = url.substringBefore("?")
        return path.endsWith(".mp3") || path.endsWith(".mp4") || path.endsWith(".m4a") ||
               path.endsWith(".aac") || path.endsWith(".opus") || path.endsWith(".ogg") ||
               path.endsWith(".wav") || path.endsWith(".flac") || path.endsWith(".mkv")
    }

    /**
     * Matches known major platforms against extractor compatibilities.
     */
    fun isSupportedSocialPlatform(url: String): Boolean {
        return url.contains("youtube.com") || url.contains("youtu.be") ||
               url.contains("instagram.com") || url.contains("facebook.com") ||
               url.contains("fb.watch") || url.contains("tiktok.com") ||
               url.contains("twitter.com") || url.contains("x.com") ||
               url.contains("soundcloud.com") || url.contains("pinterest.com") ||
               url.contains("reddit.com") || url.contains("vimeo.com") ||
               url.contains("streamable.com") || url.contains("bilibili.com")
    }

    /**
     * Performs a non-blocking light probe (pings HEAD) to see if the content-type returned is already direct media.
     * This avoids running full yt-dlp/Cobalt extraction pipelines for URLs that are already playable media files.
     */
    suspend fun probeIfDirectMedia(url: String): Song? {
        val cleanUrl = sanitizeUrl(url)
        if (cleanUrl.isBlank()) return null

        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                // If it already ends with media extension, bypass head checking & directly resolve
                if (hasDirectMediaExtension(cleanUrl.lowercase())) {
                    val lastSegment = cleanUrl.substringAfterLast("/").substringBefore("?")
                    val title = if (lastSegment.isNotBlank() && lastSegment.contains(".")) {
                        lastSegment.substringBeforeLast(".")
                    } else {
                        "Direct Media Link"
                    }
                    return@withContext createDirectSongObject(cleanUrl, title)
                }

                // Rapid HEAD check to check content-type
                val request = Request.Builder()
                    .url(cleanUrl)
                    .head()
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .build()

                probeClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val contentType = response.header("Content-Type") ?: ""
                        Log.d(TAG, "Probe success for URL $cleanUrl, Content-Type: $contentType")
                        if (contentType.startsWith("audio/", ignoreCase = true) || 
                            contentType.startsWith("video/", ignoreCase = true) || 
                            contentType.contains("application/ogg", ignoreCase = true) ||
                            contentType.contains("application/octet-stream", ignoreCase = true) && response.header("Content-Length")?.toLongOrNull() ?: 0L > 1000000L
                        ) {
                            val title = response.header("Content-Disposition")?.let { disp ->
                                if (disp.contains("filename=")) {
                                    disp.substringAfter("filename=").replace("\"", "").trim()
                                } else null
                            } ?: run {
                                val parsedUri = Uri.parse(cleanUrl)
                                parsedUri.lastPathSegment ?: "Direct Media Link"
                            }
                            return@withContext createDirectSongObject(cleanUrl, title)
                        }
                    }
                }
                null
            } catch (e: Exception) {
                Log.w(TAG, "Header probe failed for $cleanUrl (Proceeding with normal pipeline): ${e.message}")
                null
            }
        }
    }

    private fun createDirectSongObject(url: String, title: String): Song {
        val uniqueId = "link_${UUID.randomUUID().hashCode()}"
        val isVideo = url.contains(".mp4") || url.contains("video")
        return Song(
            id = uniqueId,
            title = title.replace("/", "_").trim(),
            artist = "Direct URL",
            album = "Direct Stream",
            duration = if (isVideo) 120000L else 180000L,
            url = url,
            localUri = null,
            isDownloaded = false,
            isLocal = false,
            isVideo = isVideo,
            albumArtUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=400"
        )
    }

    /**
     * Translates deep technical exceptions into friendly action instructions.
     * Prevents the app state from becoming locked or displaying raw stack trace text to users.
     */
    fun getFriendlyErrorMessage(throwable: Throwable, url: String): String {
        Log.e(TAG, "Mapping exception for $url", throwable)
        val msg = throwable.message ?: ""
        val isYoutube = url.contains("youtube.com", ignoreCase = true) || url.contains("youtu.be", ignoreCase = true)
        val isInstagram = url.contains("instagram.com", ignoreCase = true)
        val isTiktok = url.contains("tiktok.com", ignoreCase = true)
        val isFacebook = url.contains("facebook.com", ignoreCase = true) || url.contains("fb.watch", ignoreCase = true)

        return when {
            throwable is SocketTimeoutException || msg.contains("timeout", ignoreCase = true) -> {
                "Connection timeout waiting for extraction servers. The public hosts are under load right now. Please set a custom Cobalt companion URL in Settings or try again."
            }
            throwable is UnknownHostException || throwable is ConnectException || msg.contains("connect", ignoreCase = true) -> {
                "Unable to connect to the downloader proxy. Please verify your internet connection and make sure your device is online."
            }
            throwable is org.json.JSONException || msg.contains("JSON", ignoreCase = true) || msg.contains("<DOCTYPE") || msg.contains("<html") || msg.contains("returned HTML") -> {
                "All public extractors are overloaded or protected by Cloudflare locks. Consider adding your private Cobalt companion API in Preferences to completely bypass rate limits."
            }
            msg.contains("DefinitiveExtractionException") || msg.contains("not supported by the video/audio resolver", ignoreCase = true) -> {
                "This website is not supported or the specific link cannot be fetched. Try a different social platform (e.g. YouTube, TikTok, SoundCloud, Instagram)."
            }
            msg.contains("rate limit", ignoreCase = true) || msg.contains("too many requests", ignoreCase = true) || msg.contains("429") -> {
                "Rate limit exceeded on public scraper api. Please wait a minute, try another link, or configure a custom extractor link in Preferences to avoid rate limiting."
            }
            msg.contains("403") || msg.contains("forbidden", ignoreCase = true) || msg.contains("geoblock", ignoreCase = true) -> {
                "This resource is region-restricted, geoblocked, or private (requires credentials). Public servers cannot scrape it."
            }
            isYoutube && (msg.contains("youtube") || msg.contains("400") || msg.contains("api.error")) -> {
                "Public servers frequently block YouTube requests due to IP constraints. Setting a custom companion backend in the Settings tab can resolve this."
            }
            url.isBlank() -> {
                "No URL provided. Please input a social stream URL or direct sound link."
            }
            else -> {
                // Return cleaned error message
                val defaultError = if (msg.length > 120) "All public endpoint servers are overloaded or geoblocking requests. Try pasting the link again shortly or configure a custom proxy." else msg
                "Error: $defaultError"
            }
        }
    }
}
