package com.charles.livecaptionn.update

/**
 * Turn a GitHub release body into text a person would want to read in a
 * banner.
 *
 * The sweep found the banner rendering the raw markdown — "## What's
 * Changed", "**Full Changelog**", and a full compare URL wrapping across
 * the card. Release notes here are GitHub's auto-generated ones, so this
 * handles that shape well rather than pretending to be a markdown engine:
 *
 *   ## What's Changed
 *   * Stabilize live captions … by @chartmann1590 in https://github.com/…/pull/258
 *   **Full Changelog**: https://github.com/…/compare/v1.0.143...v1.0.146
 *
 * becomes
 *
 *   What's Changed
 *   • Stabilize live captions … by @chartmann1590 in #258
 *
 * Blank lines go too: the banner shows a handful of lines, and GitHub's
 * double blank line before the changelog link shouldn't eat two of them.
 */
fun cleanReleaseNotes(markdown: String): String {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
    val cleaned = mutableListOf<String>()
    for (raw in lines) {
        var line = raw.trim()
        if (line.isEmpty()) continue
        if (CODE_FENCE.matches(line)) continue
        if (HORIZONTAL_RULE.matches(line)) continue
        if (REFERENCE_DEFINITION.matches(line)) continue
        if (TABLE_SEPARATOR.matches(line)) continue

        line = HEADING.replace(line, "$1")
        line = BLOCKQUOTE.replace(line, "")
        line = BULLET.replace(line, "• ")
        if (line.startsWith("|")) {
            line = line.trim('|').split('|').joinToString(" · ") { it.trim() }
        }

        line = cleanInline(line)

        // What survives of "**Full Changelog**: <compare url>" is a label
        // pointing at nothing, since the URL itself was dropped above.
        if (line.isEmpty() || DANGLING_LABEL.matches(line)) continue
        cleaned += line
    }
    return cleaned.joinToString("\n")
}

private fun cleanInline(text: String): String {
    var line = text
    line = IMAGE.replace(line, "$1")
    line = LINK.replace(line, "$1")
    line = REFERENCE_LINK.replace(line, "$1")
    // A pull-request or issue URL carries one useful fact, its number.
    line = GITHUB_PULL_OR_ISSUE.replace(line, "#$1")
    // Every other bare URL is noise in a banner nobody can tap through.
    line = BARE_URL.replace(line, "")
    line = BOLD.replace(line, "$1")
    line = BOLD_UNDERSCORE.replace(line, "$1")
    line = STRIKETHROUGH.replace(line, "$1")
    line = INLINE_CODE.replace(line, "$1")
    line = ITALIC.replace(line, "$1")
    line = ITALIC_UNDERSCORE.replace(line, "$1")
    line = HTML_TAG.replace(line, "")
    line = line
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
    line = ESCAPED_PUNCTUATION.replace(line, "$1")
    line = REPEATED_SPACE.replace(line, " ")
    // Dropping a URL can strand the punctuation that introduced it.
    line = line.trim().trimEnd(':', '-', '—', '·', ',').trim()
    return line
}

private val CODE_FENCE = Regex("""^(```|~~~).*$""")
private val HORIZONTAL_RULE = Regex("""^([-*_])(\s*\1){2,}$""")
private val REFERENCE_DEFINITION = Regex("""^\[[^\]]+]:\s*\S+.*$""")
private val TABLE_SEPARATOR = Regex("""^\|?[\s:|-]+\|[\s:|-]*$""")
private val HEADING = Regex("""^#{1,6}\s+(.*?)\s*#*$""")
private val BLOCKQUOTE = Regex("""^>\s?""")
private val BULLET = Regex("""^[-*+]\s+""")
private val DANGLING_LABEL = Regex("""(?i)^(full )?changelog$""")

private val IMAGE = Regex("""!\[([^\]]*)]\([^)]*\)""")
private val LINK = Regex("""\[([^\]]+)]\([^)]*\)""")
private val REFERENCE_LINK = Regex("""\[([^\]]+)]\[[^\]]*]""")
private val GITHUB_PULL_OR_ISSUE =
    Regex("""<?https?://(?:www\.)?github\.com/[^/\s]+/[^/\s]+/(?:pull|issues)/(\d+)[^\s)>]*>?""")
private val BARE_URL = Regex("""<?https?://[^\s)>]+>?""")
private val BOLD = Regex("""\*\*([^*]+)\*\*""")
private val BOLD_UNDERSCORE = Regex("""__([^_]+)__""")
private val STRIKETHROUGH = Regex("""~~([^~]+)~~""")
private val INLINE_CODE = Regex("""`([^`]+)`""")
private val ITALIC = Regex("""\*([^*]+)\*""")
private val ITALIC_UNDERSCORE = Regex("""(?<![\w])_([^_]+)_(?![\w])""")
private val HTML_TAG = Regex("""<[^>]+>""")
private val ESCAPED_PUNCTUATION = Regex("""\\([\\`*_{}\[\]()#+\-.!|>])""")
private val REPEATED_SPACE = Regex("""[ \t]{2,}""")
