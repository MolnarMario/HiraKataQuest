package com.hive.hiragana.presentation.viewmodels

import com.hive.hiragana.drawing.stroke.StrokePoint
import com.hive.hiragana.domain.model.Grade
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.PracticeAttempt
import com.hive.hiragana.domain.model.PracticeSource
import com.hive.hiragana.domain.model.StrokeDefinition
import com.hive.hiragana.domain.model.VocabularyWord
import com.hive.hiragana.domain.scoring.CellRect
import com.hive.hiragana.domain.scoring.CharacterScore
import com.hive.hiragana.domain.scoring.GeometryScore
import com.hive.hiragana.domain.scoring.GeometryScorer
import com.hive.hiragana.domain.scoring.Pt
import com.hive.hiragana.domain.scoring.ScoringMode
import com.hive.hiragana.domain.scoring.StrokeAttribution
import com.hive.hiragana.domain.scoring.WordUnitScore
import com.hive.hiragana.drawing.stroke.DrawingSession
import com.hive.hiragana.drawing.stroke.durationMillis
import kotlin.math.roundToInt

class DeckIndex(characters: List<HiraganaCharacter>, words: List<VocabularyWord>) {
    val byGlyph = characters.associateBy { it.character }
    val byKana = words.associateBy { it.kana }
    // Prepare each reference only on first use, including repeated kana in a word.
    private val references = byGlyph.mapValues { (_, entry) ->
        lazy {
            val strokes = entry.correctStrokes().map { def -> def.points.map { Pt(it.x, it.y) } }
            if (strokes.isEmpty()) null else GeometryScorer.prepare(strokes)
        }
    }

    fun reference(glyph: String) = references[glyph]?.value

    /** The timed strokes [reference] is made of, per glyph; null if any glyph has none. */
    fun correctStrokes(glyphs: List<String>): List<List<StrokeDefinition>>? =
        glyphs.map { byGlyph[it]?.correctStrokes()?.ifEmpty { null } ?: return null }

    private fun HiraganaCharacter.correctStrokes() =
        strokeAnimations.sortedBy { it.order }.filter { it.points.isNotEmpty() }
}

internal data class WritingGrade(
    val rows: List<PracticeAttempt> = emptyList(),
    val geometry: GeometryScore? = null,
    val score: CharacterScore? = null,
    val units: List<WordUnitScore>? = null,
    val average: Int? = null,
    val incomplete: Boolean = false,
)

internal data class SubmittedInk(val strokes: List<List<StrokePoint>>, val duration: Long) {
    constructor(session: DrawingSession) : this(
        session.strokes.map { it.points.toList() }.filter { it.isNotEmpty() }, session.durationMillis(),
    )
}

internal fun gradeWriting(
    item: QuizItem,
    session: SubmittedInk,
    source: PracticeSource,
    mode: ScoringMode,
    deck: DeckIndex,
    cell: CellRect?,
    cells: List<CellRect>,
    time: Long,
): WritingGrade {
    if (mode == ScoringMode.OFF) return WritingGrade()
    val ink = session.strokes.map { stroke -> stroke.map { Pt(it.x, it.y) } }
    val base = PracticeAttempt(
        character = item.answer, romaji = item.prompt, grade = Grade.GOOD, source = source,
        strokeCount = ink.size, durationMs = session.duration, createdAt = time,
    )
    fun PracticeAttempt.scored(score: CharacterScore) = copy(
        formScore = score.form.toFloat(), fitScore = score.fit?.toFloat(),
        headlineScore = score.headline.toFloat(),
    )
    if (item is CharQuizItem) {
        val reference = deck.reference(item.answer)
        if (reference == null || cell == null) return WritingGrade(listOf(base))
        val geometry = GeometryScorer.score(ink, reference, cell)
        val score = CharacterScore.combine(geometry, null, mode)
        return WritingGrade(listOf(base.scored(score)), geometry, score)
    }

    val glyphs = item.glyphs
    if (cells.size != glyphs.size) return WritingGrade(listOf(base))
    val grouped = StrokeAttribution.groupByCell(ink, cells)
    val rows = mutableListOf<PracticeAttempt>()
    val scores = mutableListOf<WordUnitScore>()
    var incomplete = false
    glyphs.forEachIndexed { index, glyph ->
        val box = cells[index]
        val strokes = grouped[index].filter { StrokeAttribution.touches(it, box) }
        if (strokes.isEmpty()) {
            incomplete = true
            return@forEachIndexed
        }
        val ref = deck.reference(glyph) ?: return@forEachIndexed
        val score = CharacterScore.combine(GeometryScorer.score(strokes, ref, box), null, mode)
        scores += WordUnitScore(glyph, score, index)
        rows += base.copy(
            character = glyph, romaji = deck.byGlyph.getValue(glyph).romaji, strokeCount = strokes.size,
        ).scored(score)
    }
    // A missing reference prevents a word score without blaming a learner for a blank.
    val average = if (scores.size == glyphs.size) scores.map { it.score.headline }.average().roundToInt() else null
    if (average != null && glyphs.size > 1) {
        val fits = scores.mapNotNull { it.score.fit }
        rows += base.copy(
            formScore = scores.map { it.score.form }.average().toFloat(),
            fitScore = fits.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            headlineScore = average.toFloat(),
        )
    }
    return WritingGrade(rows, units = scores, average = average, incomplete = incomplete)
}
