package io.github.chunkymusk.stashr

enum class Kind { FATAL, RATE_LIMIT, BOT_CHECK, NETWORK, SPACE, RETRY }

class EngineException(val kind: Kind, message: String) : Exception(message)

/** Sorts yt-dlp's errors into what to do next, and says them in plain words. */
object Errors {
    private fun has(text: String, pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(text)

    fun classify(t: String): Kind = when {
        has(t, "No space left|ENOSPC|Errno 28") -> Kind.SPACE
        has(t, "Unsupported URL|Private video|has been removed|account .*terminated|DRM protected|This video is DRM|members-only|Join this channel|not available in your country|geo.?restrict|This live event will begin") -> Kind.FATAL
        has(t, "getaddrinfo|Name or service not known|No address associated|Network is unreachable|Temporary failure in name resolution") -> Kind.NETWORK
        has(t, "HTTP Error 429|Too Many Requests") -> Kind.RATE_LIMIT
        has(t, "Sign in to confirm you.re not a bot") -> Kind.BOT_CHECK
        else -> Kind.RETRY
    }

    fun explain(stderr: String): String {
        val line = stderr.lines().lastOrNull { it.startsWith("ERROR:") } ?: stderr.lines().lastOrNull { it.isNotBlank() } ?: ""
        val m = line.removePrefix("ERROR:").trim().replace(Regex("^\\[[^\\]]+]\\s*[\\w-]+:\\s*"), "")
        return when {
            has(m, "No space left|Errno 28") -> "Your phone is out of storage. Free some space and try again."
            has(m, "Unsupported URL") -> "This link isn’t supported. Try a direct link to a video or playlist."
            has(m, "confirm your age|age-restricted|inappropriate for some users") -> "This video is age-restricted, so the site requires a signed-in account."
            has(m, "Private video") -> "This video is private."
            has(m, "members-only|Join this channel") -> "This video is for channel members only."
            has(m, "DRM") -> "This video is copy-protected (DRM) and can’t be downloaded."
            has(m, "not available in your country|geo.?restrict") -> "This video isn’t available in your country."
            has(m, "This live event will begin|Premieres in") -> "This live stream or premiere hasn’t started yet."
            has(m, "Video unavailable|has been removed|terminated") -> "This video is unavailable or was removed."
            has(m, "HTTP Error 429|Too Many Requests") -> "The site is limiting requests from your connection. Wait several minutes, or switch between Wi-Fi and mobile data."
            has(m, "not a bot") -> "YouTube wants proof you’re not a bot, which often happens on VPNs and shared networks. Turn the VPN off, or switch between Wi-Fi and mobile data."
            has(m, "HTTP Error 404|HTTP Error 410") -> "Nothing was found at this link (404). Check that it’s complete."
            has(m, "IP address is blocked") -> "The site blocks this video for your connection. Try switching between Wi-Fi and mobile data."
            has(m, "HTTP Error 403|Forbidden") -> "The site refused the download after several attempts. Try again later."
            has(m, "Requested format is not available") -> "That quality isn’t available for this video."
            has(m, "logged[- ]in|login required|account credentials|requires authentication|authentication is required|--cookies") -> "This video needs a signed-in account on the site, so it can’t be downloaded anonymously."
            has(m, "Unable to download webpage|getaddrinfo|timed out|Connection reset|Network is unreachable|name resolution") -> "Couldn’t reach the site. Check your internet connection."
            m.isEmpty() -> "Something went wrong. Try again."
            m.length > 220 -> m.take(220) + "…"
            else -> m
        }
    }
}
