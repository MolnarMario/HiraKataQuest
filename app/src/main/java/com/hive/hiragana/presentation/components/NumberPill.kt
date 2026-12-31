package com.hive.hiragana.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A setting's title on the left and its [pill] on the right. When large fonts
 * leave no room for both, the title goes above the pill.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitledPill(title: String, pill: @Composable () -> Unit) {
    // A wrapping FlowRow only drops children when its height is bounded; the
    // setup card scrolls, so both always show.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .padding(end = 12.dp),
        )
        pill()
    }
}

/**
 * One outlined pill holding "−", a value and "+". It is drawn 44dp high inside
 * 48dp touch targets and grows with the font. [value] is whatever sits in the
 * middle: plain text, or an editable field.
 */
@Composable
fun NumberPill(
    decreaseLabel: String,
    increaseLabel: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    value: @Composable () -> Unit,
) {
    Box {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(vertical = 2.dp)
                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape),
        )
        Row(
            modifier = Modifier.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton("−", decreaseLabel, canDecrease, onDecrease)
            Box(
                // Wide enough for "60:00", so the buttons rarely move.
                modifier = Modifier.widthIn(min = 48.dp * fontScaleFraction()),
                contentAlignment = Alignment.Center,
            ) {
                value()
            }
            PillButton("+", increaseLabel, canIncrease, onIncrease)
        }
    }
}

@Composable
private fun PillButton(sign: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    ) {
        Text(
            text = sign,
            style = MaterialTheme.typography.titleLarge.copy(
                // An icon in all but name, so it keeps its size.
                fontSize = 22.dp.toNonScalingSp(),
                lineHeight = 28.dp.toNonScalingSp(),
            ),
            modifier = Modifier.clearAndSetSemantics { contentDescription = label },
        )
    }
}

/**
 * One line of equal-width rounded shortcuts. Color and bold text mark the
 * selected one, as in [ChoiceRow]. [descriptions] are what a screen reader
 * says instead of a short label ("1 minute" for "1m").
 */
@Composable
fun ShortcutRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    descriptions: List<String> = labels,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelect(index) },
                    )
                    .heightIn(min = 48.dp)
                    .padding(vertical = 4.dp),
                propagateMinConstraints = true,
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) colors.secondaryContainer else colors.surface,
                    contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
                    border = BorderStroke(1.dp, colors.outline),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.semantics { contentDescription = descriptions[index] },
                        )
                    }
                }
            }
        }
    }
}
