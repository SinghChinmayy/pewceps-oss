package me.chinmaysingh.pewceps.feature.workouts.ui.detail

private val VideoIdPattern = Regex("^[A-Za-z0-9_-]{11}$")
private val UrlPattern = Regex("^(?:https?://)?([^/?#:]+)(?::\\d+)?([^?#]*)(?:\\?([^#]*))?", RegexOption.IGNORE_CASE)
private val YouTubeHosts = setOf("youtube.com", "youtube-nocookie.com")
private val PathPrefixes = listOf("shorts", "embed", "live", "v")

/**
 * The 11-character video id of a YouTube link, or null when [url] is not a YouTube video link.
 * Understands watch?v=, youtu.be/, shorts/, embed/, live/ and v/, with or without www. or m.
 */
fun parseYouTubeVideoId(url: String?): String? {
    val match = UrlPattern.find(url?.trim().orEmpty()) ?: return null
    val host = match.groupValues[1].lowercase().removePrefix("www.").removePrefix("m.")
    val segments = match.groupValues[2].split('/').filter { it.isNotEmpty() }
    val candidate = when {
        host == "youtu.be" -> segments.firstOrNull()
        host in YouTubeHosts -> when {
            segments.firstOrNull() == "watch" -> queryParam(match.groupValues[3], "v")
            segments.size >= 2 && segments[0] in PathPrefixes -> segments[1]
            else -> null
        }
        else -> null
    }
    return candidate?.takeIf { VideoIdPattern.matches(it) }
}

private fun queryParam(query: String, name: String): String? =
    query.split('&').firstNotNullOfOrNull { pair ->
        val key = pair.substringBefore('=')
        if (key == name && '=' in pair) pair.substringAfter('=') else null
    }

fun youTubeEmbedUrl(videoId: String): String = "https://www.youtube-nocookie.com/embed/$videoId"
