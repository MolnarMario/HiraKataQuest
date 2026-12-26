package com.hive.hiragana.presentation.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import com.hive.hiragana.drawing.canvas.ONE_LINE_MAX
import com.hive.hiragana.presentation.components.AutoShrinkText
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hive.hiragana.domain.model.FlowSection
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.KanaChartBuilder
import com.hive.hiragana.domain.model.PracticeSetType
import com.hive.hiragana.domain.model.TableRow
import com.hive.hiragana.domain.model.TableSection
import com.hive.hiragana.domain.model.VocabularyWord
import com.hive.hiragana.domain.scoring.CharacterScoreSummary
import com.hive.hiragana.presentation.components.CategoryFilter
import com.hive.hiragana.presentation.components.PrintFontFamily
import com.hive.hiragana.presentation.components.toNonScalingSp
import com.hive.hiragana.presentation.theme.LocalKanaColors
import com.hive.hiragana.presentation.theme.scoreSpectrumColor

// ---- Practice-set selection mode & manager -----------------------------

/**
 * Whether leaving the set builder would lose picks. [savedMembers] is the
 * edited set's stored members, or null for a new set. Order doesn't count.
 */
internal fun hasUnsavedSelection(selected: List<String>, savedMembers: List<String>?): Boolean =
    if (savedMembers == null) selected.isNotEmpty() else selected.toSet() != savedMembers.toSet()

/**
 * What the set builder's "Select…" menu picks from [values]: everything when
 * [below] is null, otherwise the items scoring under it, plus the never-scored
 * ones unless [excludeUnstudied].
 */
internal fun smartSelection(
    values: List<String>,
    scoreOf: (String) -> Int?,
    below: Int?,
    excludeUnstudied: Boolean,
): List<String> =
    if (below == null) {
        values
    } else {
        values.filter { value -> scoreOf(value)?.let { it < below } ?: !excludeUnstudied }
    }

/** One selectable entry (character glyph or word kana) shown during selection. */
private data class SelectionRow(
    val value: String,
    val glyph: String,
    val label: String,
    // Pre-normalized glyph + reading + meaning/id, for whitespace/case-insensitive search.
    val search: String,
)

/**
 * Selection mode: the FULL list for one tab+script (ignoring the Study Scope
 * opt-ins), with a selection header bar (live count, Select all / Deselect all
 * / Save) replacing the normal chrome. A plain tap toggles a row; a drag across
 * rows toggles a range immediately (no hold delay) and auto-scrolls near the
 * edges so long lists stay reachable in one gesture.
 */
@Composable
internal fun SelectionModeContent(
    type: PracticeSetType,
    editing: Boolean,
    characters: List<HiraganaCharacter>,
    words: List<VocabularyWord>,
    scoreStats: Map<String, CharacterScoreSummary>,
    pronunciation: (VocabularyWord) -> String,
    selectedValues: List<String>,
    onToggle: (String) -> Unit,
    onSetSelected: (String, Boolean) -> Unit,
    onSelectAll: (List<String>) -> Unit,
    onDeselectAll: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    // Category filter (word sets only): pick topical groups so a "Family"/"Food"
    // set is a couple of taps. Derived from the passed (script-filtered) words,
    // so it's empty (and the control hidden) for katakana / character sets.
    val availableCategories = remember(words) {
        words.mapNotNull { it.category }.distinct().sorted()
    }
    val selectedCategories = remember { mutableStateListOf<String>() }
    val visibleWords = remember(words, selectedCategories.toList()) {
        if (selectedCategories.isEmpty()) words
        else words.filter { it.category in selectedCategories }
    }
    val rows = remember(type, characters, visibleWords) {
        if (type == PracticeSetType.CHARACTERS) {
            characters.map {
                SelectionRow(
                    value = it.character,
                    glyph = it.character,
                    label = it.romaji,
                    search = "${it.character} ${it.romaji} ${it.id}".searchNormalize(),
                )
            }
        } else {
            visibleWords.map {
                SelectionRow(
                    value = it.kana,
                    glyph = it.kana,
                    label = it.meaning,
                    search = "${it.kana} ${pronunciation(it)} ${it.meaning}".searchNormalize(),
                )
            }
        }
    }
    // O(1) membership for the rows (the backing list's .contains is O(n)); this
    // read also subscribes the list to selection changes so rows recompose.
    val selectedSet = selectedValues.toSet()
    val noun = if (type == PracticeSetType.CHARACTERS) "characters" else "words"

    var gridView by remember { mutableStateOf(false) }

    // Search filters the list/grid by glyph, reading, or meaning (session-local).
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val normalizedQuery = remember(query) { query.trim().searchNormalize() }
    val filteredRows = remember(rows, normalizedQuery) {
        if (normalizedQuery.isEmpty()) rows
        else rows.filter { it.search.contains(normalizedQuery) }
    }
    // The chart grid (Characters only) needs the actual HiraganaCharacters, not
    // the flattened SelectionRows, to feed KanaChartBuilder — filtered by the
    // same query so search behaves identically in both grid layouts.
    val filteredCharacters = remember(characters, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            characters
        } else {
            characters.filter {
                "${it.character} ${it.romaji} ${it.id}".searchNormalize().contains(normalizedQuery)
            }
        }
    }

    // List-mode sort by scored history (session-local); grid mode keeps deck order.
    var selectionSort by remember { mutableStateOf(ItemSort.DEFAULT) }
    val sortedRows = remember(filteredRows, selectionSort, scoreStats) {
        filteredRows.sortedByScore(selectionSort) { scoreStats[it.value] }
    }

    // "Select…" opens a smart-select popup: cap the selection to items scoring under
    // a threshold (default 85, hard to reach), optionally excluding items never
    // studied. Transient — reset to defaults each time the popup opens.
    var allMenuOpen by remember { mutableStateOf(false) }
    var capEnabled by remember { mutableStateOf(true) }
    var threshold by remember { mutableIntStateOf(85) }
    var excludeUnstudied by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Two rows: sharing one with all seven controls left the title "…" and
        // the count "2 …" at 384dp.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            IconButton(onClick = onCancel) {
                Icon(imageVector = Icons.Filled.Close, contentDescription = "Cancel selection")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (editing) "Edit $noun" else "Select $noun",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${selectedValues.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onSave,
                enabled = selectedValues.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { Text("Save") }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Search the selectable list by glyph / reading / meaning. Toggles a
            // full-width field below the header; closing it clears the query.
            IconButton(
                onClick = {
                    if (searching) {
                        searching = false
                        query = ""
                    } else {
                        searching = true
                    }
                },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (searching) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = if (searching) "Close search" else "Search $noun",
                )
            }
            // Sort by scored history — list mode only (grid keeps deck order),
            // so weak items can be found while selecting. Icon-only to save room.
            if (!gridView) {
                SortMenu(
                    contentDescription = "Sort $noun",
                    label = null,
                    options = ITEM_SORT_OPTIONS,
                    selected = selectionSort,
                    onSelect = { selectionSort = it },
                )
            }
            // List ⇄ grid toggle for the selectable items (shows the mode you'd
            // switch TO, same convention as the Library's view toggle). Tap and
            // drag-select behave identically in both layouts.
            IconButton(onClick = { gridView = !gridView }, modifier = Modifier.size(40.dp)) {
                if (gridView) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = "List view",
                    )
                } else {
                    val glyphColor = LocalContentColor.current
                    Canvas(modifier = Modifier.size(22.dp), contentDescription = "Grid view") {
                        drawGridViewGlyph(glyphColor)
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Box {
                TextButton(
                    onClick = {
                        // Present the recommended weak-item selection on open.
                        capEnabled = true
                        threshold = 85
                        excludeUnstudied = true
                        allMenuOpen = true
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("Select…") }
                DropdownMenu(
                    expanded = allMenuOpen,
                    onDismissRequest = { allMenuOpen = false },
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 288.dp, max = 360.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { capEnabled = !capEnabled },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = capEnabled,
                                onCheckedChange = { capEnabled = it },
                            )
                            Text(
                                text = "Only under a score of",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        ScoreThresholdStepper(
                            value = threshold,
                            onValueChange = { threshold = it },
                            enabled = capEnabled,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = capEnabled) {
                                    excludeUnstudied = !excludeUnstudied
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = excludeUnstudied,
                                onCheckedChange = { excludeUnstudied = it },
                                enabled = capEnabled,
                            )
                            Text(
                                text = "Exclude $noun I have not studied yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (capEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        // Search narrows only what's on screen, not this menu.
                        if (normalizedQuery.isNotEmpty()) {
                            Text(
                                text = "Search text is ignored here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                        val subset = smartSelection(
                            values = rows.map { it.value },
                            scoreOf = { scoreStats[it].avgScore() },
                            below = threshold.takeIf { capEnabled },
                            excludeUnstudied = excludeUnstudied,
                        )
                        Button(
                            onClick = {
                                onSelectAll(subset)
                                allMenuOpen = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        ) { Text("Replace selection (${subset.size})") }
                    }
                }
            }
            TextButton(
                onClick = onDeselectAll,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text("None") }
        }
        if (searching) {
            PracticeSetSearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = "Search $noun",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (type == PracticeSetType.WORDS && availableCategories.isNotEmpty()) {
            CategoryFilter(
                categories = availableCategories,
                selected = selectedCategories.toSet(),
                onToggle = { c ->
                    if (c in selectedCategories) selectedCategories.remove(c)
                    else selectedCategories.add(c)
                },
                onClear = { selectedCategories.clear() },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider()
        when {
            filteredRows.isEmpty() -> NoMatchesMessage(query.trim(), noun)
            // Characters get the gojūon chart layout (same as the Library's
            // browse grid) so a letter is as easy to find here as it is there;
            // words keep the adaptive card grid — there's no table for them.
            gridView && type == PracticeSetType.CHARACTERS -> SelectableCharacterChart(
                filteredCharacters, selectedSet, onToggle, onSetSelected,
            )
            gridView -> SelectableGrid(filteredRows, selectedSet, onToggle, onSetSelected)
            else -> SelectableList(sortedRows, selectedSet, scoreStats, onToggle, onSetSelected)
        }
    }
}

/**
 * Score-cap editor for the "Select…" popup: a numeric box flanked by −/+ steppers,
 * followed by [quickPicks] chips (common thresholds) to the right of "+". Steppers
 * step the value; typing works the other way; a chip jumps straight to it. Clamps
 * to 1..99 (a whole number under a perfect 100) and snaps the box back. The stepper
 * + chips sit in a [FlowRow] so the chips wrap to a second line on narrow popups.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ScoreThresholdStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    quickPicks: List<Int> = listOf(70, 80, 90, 99),
) {
    fun clamp(n: Int) = n.coerceIn(1, 99)
    var text by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value) {
        if (text.toIntOrNull() != value) text = value.toString()
    }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalIconButton(
                onClick = { onValueChange(clamp(value - 1)) },
                enabled = enabled && value > 1,
            ) {
                Text(text = "−", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(
                value = text,
                onValueChange = { new ->
                    if (new.length <= 2 && new.all { it.isDigit() }) {
                        val n = new.toIntOrNull()
                        if (n == null) {
                            text = new // allow a transient empty field
                        } else {
                            // Clamp on input so the box always shows the value in
                            // effect, even when the clamp lands on the current one
                            // (typing "0" while value is already 1) — otherwise
                            // the LaunchedEffect never fires and the box desyncs.
                            val clamped = clamp(n)
                            text = clamped.toString()
                            onValueChange(clamped)
                        }
                    }
                },
                enabled = enabled,
                modifier = Modifier.width(72.dp),
                textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )
            FilledTonalIconButton(
                onClick = { onValueChange(clamp(value + 1)) },
                enabled = enabled && value < 99,
            ) {
                Text(text = "+", style = MaterialTheme.typography.titleMedium)
            }
        }
        quickPicks.forEach { pick ->
            FilterChip(
                modifier = Modifier.align(Alignment.CenterVertically),
                selected = enabled && value == pick,
                onClick = { onValueChange(clamp(pick)) },
                enabled = enabled,
                label = { Text(pick.toString()) },
            )
        }
    }
}

/**
 * The list layout for selection mode: one full-width [SelectableRow] per item.
 * Tap toggles; a vertical drag toggles a range immediately (no hold delay) and
 * auto-scrolls near the top/bottom edge so long lists stay reachable.
 */
@Composable
private fun SelectableList(
    rows: List<SelectionRow>,
    selectedSet: Set<String>,
    scoreStats: Map<String, CharacterScoreSummary>,
    onToggle: (String) -> Unit,
    onSetSelected: (String, Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
    // pointerInput is keyed only on `rows` (re-keying on the selection would cancel an
    // in-progress drag), so read the selection through rememberUpdatedState to avoid a
    // stale closure inverting drag-to-deselect after the first selection.
    val liveSelected by rememberUpdatedState(selectedSet)
    var dragTarget by remember { mutableStateOf(true) }
    var dragActive by remember { mutableStateOf(false) }
    var lastDragIndex by remember { mutableIntStateOf(-1) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableIntStateOf(0) }

    // A new (re-sorted) rows identity means the order changed — return to the top
    // so the new first items are visible rather than the previous order's tail.
    LaunchedEffect(rows) { listState.scrollToItem(0) }

    fun indexAt(y: Float): Int? =
        listState.layoutInfo.visibleItemsInfo
            .firstOrNull { y >= it.offset && y <= it.offset + it.size }?.index

    fun applyRange(toIndex: Int) {
        if (toIndex < 0 || toIndex >= rows.size) return
        val from = if (lastDragIndex < 0) toIndex else lastDragIndex
        val range = if (toIndex >= from) from..toIndex else toIndex..from
        for (i in range) onSetSelected(rows[i].value, dragTarget)
        lastDragIndex = toIndex
    }

    LaunchedEffect(dragActive) {
        if (!dragActive) return@LaunchedEffect
        while (dragActive) {
            val h = viewportHeight.toFloat()
            if (h > 0f) {
                val delta = when {
                    pointerY < h * 0.12f -> -h * 0.03f
                    pointerY > h * 0.88f -> h * 0.03f
                    else -> 0f
                }
                if (delta != 0f) {
                    listState.scrollBy(delta)
                    indexAt(pointerY)?.let { applyRange(it) }
                }
            }
            withFrameNanos { }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeight = it.height }
            .pointerInput(rows) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val idx = indexAt(offset.y)
                        if (idx != null) {
                            dragTarget = rows[idx].value !in liveSelected
                            lastDragIndex = -1
                            pointerY = offset.y
                            dragActive = true
                            applyRange(idx)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        pointerY = change.position.y
                        indexAt(change.position.y)?.let { applyRange(it) }
                    },
                    onDragEnd = { dragActive = false; lastDragIndex = -1 },
                    onDragCancel = { dragActive = false; lastDragIndex = -1 },
                )
            },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rows, key = { "${it.value}\u0000${it.label}" }) { row ->
            SelectableRow(
                glyph = row.glyph,
                label = row.label,
                summary = scoreStats[row.value],
                selected = row.value in selectedSet,
                onClick = { onToggle(row.value) },
            )
        }
    }
}

/**
 * The grid layout for selection mode: compact square cells that wrap. Tap
 * toggles; a drag sweeps a range (in reading order) immediately, with the same
 * edge auto-scroll as the list.
 */
@Composable
private fun SelectableGrid(
    rows: List<SelectionRow>,
    selectedSet: Set<String>,
    onToggle: (String) -> Unit,
    onSetSelected: (String, Boolean) -> Unit,
) {
    val gridState = rememberLazyGridState()
    // pointerInput is keyed only on `rows` (re-keying on the selection would cancel an
    // in-progress drag), so read the selection through rememberUpdatedState to avoid a
    // stale closure inverting drag-to-deselect after the first selection.
    val liveSelected by rememberUpdatedState(selectedSet)
    var dragTarget by remember { mutableStateOf(true) }
    var dragActive by remember { mutableStateOf(false) }
    var lastDragIndex by remember { mutableIntStateOf(-1) }
    var pointerX by remember { mutableFloatStateOf(0f) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableIntStateOf(0) }

    fun indexAt(x: Float, y: Float): Int? =
        gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            x >= info.offset.x && x <= info.offset.x + info.size.width &&
                y >= info.offset.y && y <= info.offset.y + info.size.height
        }?.index

    fun applyRange(toIndex: Int) {
        if (toIndex < 0 || toIndex >= rows.size) return
        val from = if (lastDragIndex < 0) toIndex else lastDragIndex
        val range = if (toIndex >= from) from..toIndex else toIndex..from
        for (i in range) onSetSelected(rows[i].value, dragTarget)
        lastDragIndex = toIndex
    }

    LaunchedEffect(dragActive) {
        if (!dragActive) return@LaunchedEffect
        while (dragActive) {
            val h = viewportHeight.toFloat()
            if (h > 0f) {
                val delta = when {
                    pointerY < h * 0.12f -> -h * 0.03f
                    pointerY > h * 0.88f -> h * 0.03f
                    else -> 0f
                }
                if (delta != 0f) {
                    gridState.scrollBy(delta)
                    indexAt(pointerX, pointerY)?.let { applyRange(it) }
                }
            }
            withFrameNanos { }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 68.dp),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportHeight = it.height }
            .pointerInput(rows) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val idx = indexAt(offset.x, offset.y)
                        if (idx != null) {
                            dragTarget = rows[idx].value !in liveSelected
                            lastDragIndex = -1
                            pointerX = offset.x
                            pointerY = offset.y
                            dragActive = true
                            applyRange(idx)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        pointerX = change.position.x
                        pointerY = change.position.y
                        indexAt(change.position.x, change.position.y)?.let { applyRange(it) }
                    },
                    onDragEnd = { dragActive = false; lastDragIndex = -1 },
                    onDragCancel = { dragActive = false; lastDragIndex = -1 },
                )
            },
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(rows, key = { "${it.value}\u0000${it.label}" }) { row ->
            SelectableGridCell(
                glyph = row.glyph,
                label = row.label,
                selected = row.value in selectedSet,
                onClick = { onToggle(row.value) },
            )
        }
    }
}

/** One selectable grid cell: glyph over tiny label, tinted + checked when selected. */
@Composable
private fun SelectableGridCell(
    glyph: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    // Selected cells take the same red outline as the list rows.
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val outline = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .border(1.5.dp, outline, RoundedCornerShape(8.dp))
            // A checkbox to a screen reader, like the list rows.
            .toggleable(value = selected, role = Role.Checkbox) { onClick() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Chrome text (non-scaling): the aspect-locked cell can't
            // grow with font scale; the selection LIST is the scaling path.
            // A word that is wider than the cell wraps, then shrinks to fit.
            AutoShrinkText(
                text = glyph,
                style = LocalTextStyle.current.copy(
                    fontFamily = PrintFontFamily,
                    fontSize = when {
                        glyph.length > ONE_LINE_MAX -> 16.dp
                        glyph.length > 1 -> 18.dp
                        else -> 24.dp
                    }.toNonScalingSp(),
                ),
                minFontSize = 9.dp.toNonScalingSp(),
                textAlign = TextAlign.Center,
                maxLines = if (glyph.length > ONE_LINE_MAX) 2 else 1,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                fontSize = 10.dp.toNonScalingSp(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(16.dp),
            )
        }
    }
}

/**
 * The Characters grid for selection mode: the SAME gojūon cheat-sheet layout as
 * the Library's browse chart ([CharacterChart] / [KanaChartBuilder]) — aligned
 * vowel columns and consonant rows, with Voiced/Combined(yōon)/Extended
 * sections — instead of a plain wrapping grid, so a character is exactly as
 * easy to find while building a set as it is while browsing. Word sets keep
 * [SelectableGrid] (adaptive cards); there's no table layout for words to
 * align to.
 *
 * Tap toggles a cell. A drag sweeps a range: since this isn't a single
 * [LazyVerticalGrid] (the chart mixes fixed-column table rows and wrapping
 * flow rows), cells are hit-tested by their own reported window bounds
 * (`cellBounds`) rather than a grid index.
 */
@Composable
private fun SelectableCharacterChart(
    characters: List<HiraganaCharacter>,
    selectedSet: Set<String>,
    onToggle: (String) -> Unit,
    onSetSelected: (String, Boolean) -> Unit,
) {
    val chart = remember(characters) { KanaChartBuilder.build(characters) }
    // pointerInput is keyed only on `chart`, so read the live selection through
    // rememberUpdatedState — the same stale-closure guard as SelectableGrid.
    val liveSelected by rememberUpdatedState(selectedSet)
    val cellBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragTarget by remember { mutableStateOf(true) }
    var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun valueAt(windowPosition: Offset): String? =
        cellBounds.entries.firstOrNull { (_, bounds) -> bounds.contains(windowPosition) }?.key

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { containerCoords = it }
            .pointerInput(chart) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val coords = containerCoords ?: return@detectDragGestures
                        val value = valueAt(coords.localToWindow(offset)) ?: return@detectDragGestures
                        dragTarget = value !in liveSelected
                        onSetSelected(value, dragTarget)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val coords = containerCoords ?: return@detectDragGestures
                        valueAt(coords.localToWindow(change.position))?.let { onSetSelected(it, dragTarget) }
                    },
                    onDragEnd = {},
                    onDragCancel = {},
                )
            },
    ) {
        // Same uniform cell-size derivation as the browse CharacterChart, so
        // selection mode and browsing read as the same chart.
        val cellSize = ((maxWidth - 32.dp - ChartRowLabelWidth - 20.dp) / 5)
            .coerceIn(40.dp, 72.dp)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            chart.sections.forEach { section ->
                section.title?.let { title -> item { ChartSectionHeader(title) } }
                when (section) {
                    is TableSection -> {
                        item { ChartColumnLabels(section.columnLabels, cellSize) }
                        items(section.rows) { row ->
                            SelectableChartTableRow(
                                row = row,
                                cellSize = cellSize,
                                selectedSet = selectedSet,
                                onToggle = onToggle,
                                cellBounds = cellBounds,
                            )
                        }
                    }
                    is FlowSection -> item {
                        SelectableChartCellFlow(
                            cells = section.cells,
                            cellSize = cellSize,
                            selectedSet = selectedSet,
                            onToggle = onToggle,
                            cellBounds = cellBounds,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableChartTableRow(
    row: TableRow,
    cellSize: Dp,
    selectedSet: Set<String>,
    onToggle: (String) -> Unit,
    cellBounds: MutableMap<String, Rect>,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.rowLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.dp.toNonScalingSp(),
                lineHeight = 16.dp.toNonScalingSp(),
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(ChartRowLabelWidth),
        )
        row.cells.forEach { character ->
            if (character != null) {
                SelectableChartCell(
                    character = character,
                    selected = character.character in selectedSet,
                    onClick = { onToggle(character.character) },
                    modifier = Modifier.size(cellSize),
                    cellBounds = cellBounds,
                )
            } else {
                Spacer(Modifier.size(cellSize))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectableChartCellFlow(
    cells: List<HiraganaCharacter>,
    cellSize: Dp,
    selectedSet: Set<String>,
    onToggle: (String) -> Unit,
    cellBounds: MutableMap<String, Rect>,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ChartRowLabelWidth + 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        cells.forEach { character ->
            SelectableChartCell(
                character = character,
                selected = character.character in selectedSet,
                onClick = { onToggle(character.character) },
                modifier = Modifier.size(cellSize),
                cellBounds = cellBounds,
            )
        }
    }
}

/** One chart cell in selection mode: [ChartCell]'s layout, tinted + checked when selected. */
@Composable
private fun SelectableChartCell(
    character: HiraganaCharacter,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cellBounds: MutableMap<String, Rect>,
) {
    // Drop this cell's hit-test rect when it leaves composition (scrolled out,
    // or filtered away by the search). A stale rect would overlap whichever
    // cell moved into its old spot and let a drag select an unseen character.
    DisposableEffect(character.character, cellBounds) {
        val value = character.character
        onDispose { cellBounds.remove(value) }
    }
    // Selected cells take the same red outline as the list rows.
    val container = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val outline = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Box(
        modifier = modifier
            .onGloballyPositioned { cellBounds[character.character] = it.boundsInWindow() }
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .border(1.5.dp, outline, RoundedCornerShape(8.dp))
            // A checkbox to a screen reader, like the list rows.
            .toggleable(value = selected, role = Role.Checkbox) { onClick() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = character.character,
                fontFamily = PrintFontFamily,
                fontSize = if (character.character.length > 1) {
                    16.dp.toNonScalingSp()
                } else {
                    22.dp.toNonScalingSp()
                },
                maxLines = 1,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = character.romaji,
                fontSize = 11.dp.toNonScalingSp(),
                // The inherited line height grows with the system font and pushed
                // the romaji out of the fixed-size cell.
                lineHeight = 14.dp.toNonScalingSp(),
                maxLines = 1,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(16.dp),
            )
        }
    }
}

/** What a [SelectableRow] spends beside its text: list and card padding, the checkbox and its gap. */
private val SelectableRowChrome = 32.dp + 24.dp + 60.dp

/**
 * One row in selection mode — mirrors the Library browse row so past performance
 * is visible while building a set: a checkbox, the glyph, its reading/meaning, and
 * an "avg · best" line, with the card tinted by score (neutral when unpracticed).
 * Selection is shown by the checkbox + a primary border (kept legible over the tint).
 */
@Composable
private fun SelectableRow(
    glyph: String,
    label: String,
    summary: CharacterScoreSummary?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val avg = summary.avgScore()
    val best = summary.bestScore()
    val container = avg?.let { scoreSpectrumColor(it, LocalKanaColors.current.isDark) }
        ?: MaterialTheme.colorScheme.surfaceVariant
    val subtitle = when {
        avg != null && best != null -> "avg $avg · best $best"
        avg != null -> "avg $avg"
        else -> "Not practiced yet"
    }
    // As in the Library's rows, a long word's kana goes above its meaning
    // instead of squeezing it out. Kana are one em wide.
    val glyphStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = PrintFontFamily)
    val glyphWidth = with(LocalDensity.current) { (glyphStyle.fontSize * glyph.length).toDp() }
    val rowWidth = LocalConfiguration.current.screenWidthDp.dp - SelectableRowChrome
    val stacked = glyphWidth > rowWidth * 0.55f
    val kana: @Composable () -> Unit = {
        AutoShrinkText(
            text = glyph,
            style = glyphStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
            if (!stacked) kana()
            Column(modifier = Modifier.weight(1f)) {
                if (stacked) kana()
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
