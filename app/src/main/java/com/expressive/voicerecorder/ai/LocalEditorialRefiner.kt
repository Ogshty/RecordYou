package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSummary
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.EditorialStyle
import com.expressive.voicerecorder.model.TranscriptSegment

/**
 * Fast, deterministic on-device Russian/English editorial refiner used as a zero-dependency
 * cleanup stage or fallback when Gemini Nano / Ollama is unavailable.
 */
object LocalEditorialRefiner {

    private val russianFillerRegex = Regex(
        """(?<=^|[\s,.;:!?])(э+[-–—]?э*|м+[-–—]?м*|а+[-–—]?а*|ну|типа|как бы|короче говоря|короче|в общем-то|в общем|собственно говоря|собственно|значит так|значит|так сказать|вот)(?=$|[\s,.;:!?])""",
        setOf(RegexOption.IGNORE_CASE)
    )

    private val englishFillerRegex = Regex(
        """(?<=^|[\s,.;:!?])(u+h+|u+m+|e+r+|you know|sort of|kind of|basically|literally)(?=$|[\s,.;:!?])""",
        setOf(RegexOption.IGNORE_CASE)
    )

    fun cleanText(raw: String, removeFillers: Boolean, style: EditorialStyle): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        if (removeFillers && style != EditorialStyle.FAITHFUL) {
            text = russianFillerRegex.replace(text, " ")
            text = englishFillerRegex.replace(text, " ")
        }

        // Collapse duplicate punctuation/spaces created by filler removal
        text = text.replace(Regex("""\s+([,.;:!?])"""), "$1")
            .replace(Regex("""([,.;:!?])\s*[,;]+"""), "$1")
            .replace(Regex("""^[,\s.;:—-]+"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

        if (text.isEmpty()) return raw.trim()

        // Capitalize first letter and sentence starts after . ! ?
        val sb = StringBuilder(text.length)
        var capitalizeNext = true
        for (ch in text) {
            if (capitalizeNext && ch.isLetter()) {
                sb.append(ch.uppercaseChar())
                capitalizeNext = false
            } else {
                sb.append(ch)
                if (ch == '.' || ch == '!' || ch == '?') {
                    capitalizeNext = true
                } else if (!ch.isWhitespace()) {
                    capitalizeNext = false
                }
            }
        }
        var result = sb.toString().trim()
        if (result.isNotEmpty() && result.last() !in setOf('.', '!', '?')) {
            result += "."
        }
        return result
    }

    fun buildRefinedResult(
        rawSegments: List<Pair<LongRange, String>>,
        bookmarks: List<BookmarkMarker>,
        removeFillers: Boolean,
        style: EditorialStyle,
        providerLabel: String
    ): AiTranscriptionResult {
        val segments = rawSegments
            .filter { it.second.isNotBlank() }
            .map { (range, raw) ->
                val clean = cleanText(raw, removeFillers = removeFillers, style = style)
                TranscriptSegment(
                    speaker = "Спикер 1",
                    startMs = range.first,
                    endMs = range.last.coerceAtLeast(range.first + 100L),
                    rawText = raw.trim(),
                    cleanText = clean
                )
            }

        val allSentences = segments
            .flatMap { it.cleanText.split(Regex("""(?<=[.!?])\s+""")) }
            .map { it.trim() }
            .filter { it.length > 4 }

        val title = allSentences.firstOrNull()
            ?.replace(Regex("""[.!?]+$"""), "")
            ?.split(Regex("""\s+"""))
            ?.take(5)
            ?.joinToString(" ")
            ?.ifBlank { "Голосовая заметка" }
            ?: "Голосовая заметка"

        val summary = if (allSentences.isEmpty()) {
            "Речь не обнаружена."
        } else {
            val picked = if (allSentences.size <= 3) {
                allSentences
            } else {
                listOf(allSentences.first(), allSentences[allSentences.size / 2], allSentences.last())
            }
            val bookmarkNote = if (bookmarks.isNotEmpty()) {
                " Отмечено меток: ${bookmarks.size}."
            } else ""
            picked.joinToString(" ") + bookmarkNote
        }

        val actionRegex = Regex(
            """(?<=^|[\s,.;:!?])(нужно|надо|необходимо|сделать|отправить|проверить|подготовить|написать|позвонить|купить|запланировать|todo|need to|should)(?=$|[\s,.;:!?])""",
            RegexOption.IGNORE_CASE
        )
        val actions = allSentences
            .filter { actionRegex.containsMatchIn(it) }
            .distinct()
            .take(5)

        return AiTranscriptionResult(
            suggestedTitle = title,
            segments = segments,
            summary = AiSummary(
                summary = summary,
                actionItems = actions,
                tags = listOf("Офлайн", "На устройстве"),
                providerUsed = providerLabel
            )
        )
    }
}
