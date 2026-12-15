package com.flipnative.app.model

object TitleCleaner {
    private val parenRegex = Regex("""\s*\([^)]*\)""")
    private val bracketRegex = Regex("""\s*\[[^\]]*]""")
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val trailingTheRegex = Regex("""^(.+),\s*The$""", RegexOption.IGNORE_CASE)
    private val unsafeFolderChars = Regex("""[<>:"/\\|?*]""")

    /**
     * Removes all (...) and [...] tags such as (USA), (Rev 1), (En,Fr,Es), (NDSi Enhanced)
     * so Flip Native displays clean titles everywhere in the UI.
     */
    fun cleanDisplayTitle(rawName: String): String {
        var name = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .removeSuffix(".nds")
            .removeSuffix(".NDS")
            .removeSuffix(".dsi")
            .removeSuffix(".DSI")

        name = parenRegex.replace(name, "")
        name = bracketRegex.replace(name, "")
        name = multiSpaceRegex.replace(name, " ").trim()

        val theMatch = trailingTheRegex.matchEntire(name)
        if (theMatch != null) {
            name = "The ${theMatch.groupValues[1].trim()}"
        }
        return name.ifBlank { "Untitled DS Game" }
    }

    /**
     * Generates a clean, human-readable folder name for Native Builds
     * (never numeric title IDs and never region/revision tags).
     */
    fun toBuildFolderName(rawOrCleanTitle: String): String {
        val clean = cleanDisplayTitle(rawOrCleanTitle)
        return unsafeFolderChars.replace(clean, "").trim().ifBlank { "DS Game" }
    }
}
