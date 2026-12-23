package com.openmusicguessr.app.core.offline

import java.io.File

/**
 * Pure helpers that decide where a downloaded track is stored. Files follow the same
 * artist/album folder layout Jellyfin uses, inside the public `/Music` directory:
 *
 * `Music/<Artist>/<Album>/<Artist> - <Title>.<ext>`
 *
 * Everything here is intentionally free of Android APIs so it can be unit-tested on the JVM.
 */
object OfflinePaths {

    const val MUSIC_ROOT = "Music"
    const val UNKNOWN_ARTIST = "Unknown Artist"
    const val UNKNOWN_ALBUM = "Unknown Album"
    const val DEFAULT_EXTENSION = "mp3"
    const val DEFAULT_MIME_TYPE = "audio/mpeg"

    private const val MAX_SEGMENT_LENGTH = 80
    private const val MAX_FILE_BASE_LENGTH = 150
    private val invalidSegmentChars = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    private val whitespace = Regex("""\s+""")

    /**
     * Makes a single path segment safe on every file system and for MediaStore, while keeping
     * readable names such as `AC/DC` -> `AC-DC` and `Beyoncé` -> `Beyoncé`.
     */
    fun sanitizeSegment(raw: String?, fallback: String): String {
        val cleaned = raw.orEmpty()
            .replace(invalidSegmentChars, "-")
            .replace(whitespace, " ")
            .trim()
        val truncated = truncateCodePoints(cleaned, MAX_SEGMENT_LENGTH)
            .trim('.', ' ', '-')
        return truncated.ifBlank { fallback }
    }

    /** Truncates without splitting a surrogate pair (emoji at the boundary). */
    private fun truncateCodePoints(value: String, maxCodePoints: Int): String {
        if (value.codePointCount(0, value.length) <= maxCodePoints) return value
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints))
    }

    /** Relative folder below the public music directory, e.g. `Music/AC-DC/Back in Black`. */
    fun relativeFolder(artist: String?, album: String?): String {
        val artistSegment = sanitizeSegment(artist, UNKNOWN_ARTIST)
        val albumSegment = sanitizeSegment(album, UNKNOWN_ALBUM)
        return "$MUSIC_ROOT/$artistSegment/$albumSegment"
    }

    /**
     * MediaStore stores `RELATIVE_PATH` with a trailing slash. Downloads persist the full
     * `Music/<Artist>/<Album>/<file>` path, so the folder is normalized here.
     */
    fun mediaStoreFolder(relativePath: String): String? {
        val base = relativePath.trim().substringBeforeLast('/', "").trimEnd('/')
        return base.takeIf { it.isNotBlank() }?.plus("/")
    }

    /** File name including the extension. A container/header hint wins over the MIME mapping. */
    fun fileName(
        artist: String?,
        title: String,
        mimeType: String?,
        fileExtensionHint: String? = null,
    ): String {
        val artistSegment = sanitizeSegment(artist, UNKNOWN_ARTIST)
        val titleSegment = sanitizeSegment(title, "Track")
        val base = truncateCodePoints(
            "$artistSegment - $titleSegment".trim(),
            MAX_FILE_BASE_LENGTH,
        )
            .trim()
            .trim('.', ' ', '-')
            .ifBlank { "Track" }
        val extension = sanitizeExtension(fileExtensionHint) ?: extensionForMime(mimeType)
        return "$base.$extension"
    }

    /** Unique temporary name that keeps the real extension while a replacement is being written. */
    fun temporaryFileName(canonicalName: String): String {
        val dot = canonicalName.lastIndexOf('.')
        val base = if (dot > 0) canonicalName.substring(0, dot) else canonicalName
        val extension = if (dot > 0) canonicalName.substring(dot) else ""
        return "$base.omg-tmp-${System.currentTimeMillis()}$extension"
    }

    /** Only accepts a short alphanumeric extension so header/container values cannot inject paths. */
    fun sanitizeExtension(raw: String?): String? {
        val extension = raw
            ?.substringBefore(',')
            ?.trim()
            ?.trimStart('.')
            ?.lowercase()
            .orEmpty()
        return extension.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
    }

    /** Maps a Jellyfin `Container` value (`flac`, `m4a`, ...) to a file extension. */
    fun extensionForContainer(container: String?): String? = when (sanitizeExtension(container)) {
        "mp3" -> "mp3"
        "flac" -> "flac"
        "m4a", "mp4", "aac", "alac" -> "m4a"
        "ogg", "oga" -> "ogg"
        "opus" -> "opus"
        "wav", "wave" -> "wav"
        "aiff", "aif" -> "aiff"
        "webm" -> "webm"
        "wma" -> "wma"
        else -> null
    }

    /** Extracts the extension from a `Content-Disposition: ... filename="track.flac"` header. */
    fun extensionFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE)
            .find(header) ?: return null
        val fileName = match.groupValues.getOrNull(1).orEmpty()
        return sanitizeExtension(fileName.substringAfterLast('.', ""))
    }

    /**
     * Some Jellyfin versions answer `application/octet-stream` for untouched originals; reject
     * only clearly non-audio payloads such as HTML login pages or JSON errors.
     */
    fun isLikelyAudioContentType(raw: String?): Boolean {
        val mime = raw?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (mime.isEmpty()) return true
        return mime.startsWith("audio/") ||
            mime == "application/ogg" ||
            mime == "application/octet-stream" ||
            mime == "binary/octet-stream"
    }

    /**
     * Detects the real container from the first bytes of a downloaded file. Used only when neither
     * the Jellyfin container nor a Content-Disposition filename is available, so an original FLAC
     * served as `application/octet-stream` is not mislabelled as MP3.
     */
    fun detectExtensionFromMagic(bytes: ByteArray): String? {
        fun startsWith(vararg values: Int): Boolean =
            bytes.size >= values.size && values.indices.all {
                (bytes[it].toInt() and 0xFF) == values[it]
            }

        fun ascii(offset: Int, text: String): Boolean {
            if (bytes.size < offset + text.length) return false
            return text.indices.all { index ->
                (bytes[offset + index].toInt() and 0xFF) == text[index].code
            }
        }

        return when {
            ascii(0, "fLaC") -> "flac"
            ascii(0, "OggS") -> "ogg"
            ascii(0, "ID3") -> "mp3"
            ascii(0, "RIFF") && ascii(8, "WAVE") -> "wav"
            ascii(4, "ftyp") -> "m4a"
            startsWith(0x1A, 0x45, 0xDF, 0xA3) -> "webm"
            bytes.size >= 2 &&
                (bytes[0].toInt() and 0xFF) == 0xFF &&
                (bytes[1].toInt() and 0xE0) == 0xE0 -> "mp3"
            else -> null
        }
    }

    /** Reads only the file header; never loads the whole downloaded file into memory. */
    fun detectExtensionFromFile(file: File): String? = runCatching {
        val header = ByteArray(HEADER_BYTES)
        val read = file.inputStream().use { input -> input.read(header) }
        if (read <= 0) null else detectExtensionFromMagic(header.copyOf(read))
    }.getOrNull()

    private const val HEADER_BYTES = 32

    /** Maps an HTTP `Content-Type`/MediaStore MIME type to a sensible file extension. */
    fun extensionForMime(mimeType: String?): String {
        val mime = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return when (mime) {
            "audio/mpeg", "audio/mp3", "audio/mpeg3", "audio/x-mpeg-3", "audio/x-mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac", "audio/x-aac" -> "m4a"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/ogg", "application/ogg", "audio/x-ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "wav"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            "audio/webm" -> "webm"
            else -> DEFAULT_EXTENSION
        }
    }

    /** Normalizes a server response type into an audio MIME type MediaStore accepts. */
    fun normalizeMimeType(raw: String?): String {
        val mime = raw?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return when {
            mime == "application/ogg" -> "audio/ogg"
            mime.startsWith("audio/") -> mime
            else -> DEFAULT_MIME_TYPE
        }
    }

    /** MIME type for a known file extension, used when the server sends a generic type. */
    fun mimeTypeForExtension(extension: String?): String = when (sanitizeExtension(extension)) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        "aiff" -> "audio/aiff"
        "webm" -> "audio/webm"
        "wma" -> "audio/x-ms-wma"
        else -> DEFAULT_MIME_TYPE
    }
}
