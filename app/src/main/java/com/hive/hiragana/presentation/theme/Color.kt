package com.hive.hiragana.presentation.theme

import androidx.compose.ui.graphics.Color

// Brand — light scheme. The red is the launcher icon's flag red. Solid red is for
// the main action; selected and secondary buttons are gray with red content.
val FlagRed = Color(0xFFBC002D)
val FlagRedContainer = Color(0xFFE3E5EA)
val OnFlagRedContainer = Color(0xFF40000A)
val GraySecondary = Color(0xFF4D515B)
val LightBackground = Color(0xFFFFFFFF)
// Cool grays, no cream, brown or pink (owner's call, 2026-12-25). Every role is
// set because an unset one falls back to Material's lavender.
val LightSurfaceVariant = Color(0xFFE9EBEF)
val LightOnSurfaceVariant = Color(0xFF4D515B)
val LightOutline = Color(0xFF7D828D)
val LightOutlineVariant = Color(0xFFD5D8DE)
val LightContainerLow = Color(0xFFFBFBFC)
val LightContainer = Color(0xFFF7F8FA)
val LightContainerHigh = Color(0xFFF5F6F8)
val LightContainerHighest = Color(0xFFF1F2F5)
val SelectedContainer = Color(0xFFD9DCE3)
val OnSelectedContainer = FlagRed
val BadgeContainer = Color(0xFFDFE2E8)
val OnBadgeContainer = Color(0xFF2B2F38)

// Canvas ("paper")
val PaperWhite = Color(0xFFFFFFFF)
val InkBlack = Color(0xFF20222E)
val GhostGrey = Color(0xFFD9D9E0)
val GridBorder = Color(0xFF8D99A6)
val GridGuide = Color(0xFFC7CFD8)
val DiagramStroke = Color(0xFF6B7280)
val DriftOrange = Color(0xFFC96A00)

// Brand — dark scheme: the same red, lifted to stay readable as text, over
// neutral near-blacks.
val FlagRedBright = Color(0xFFFF4D4D)
val OnFlagRedBright = Color(0xFF240002)
val FlagRedContainerDark = Color(0xFF8F0A27)
val GraySecondaryDark = Color(0xFFCDC6C9)
val OnGraySecondaryDark = Color(0xFF343033)
val SelectedContainerDark = Color(0xFF6E1F30)
val OnSelectedContainerDark = Color(0xFFF5E9EB)
val BadgeContainerDark = Color(0xFF413D41)
val OnBadgeContainerDark = Color(0xFFE3DEE1)
val DarkBackground = Color(0xFF131214)
val DarkOnBackground = Color(0xFFE8E4E6)
val DarkSurfaceVariant = Color(0xFF343134)
val DarkOnSurfaceVariant = Color(0xFFCDC6C9)
val DarkOutline = Color(0xFF968F92)

// Canvas ("paper") — dark appearance (see KanaColors.kt). The paper sits a
// step LIGHTER than DarkBackground so the sheet still reads as a card.
val NightPaper = Color(0xFF1F1D1F)
val InkChalk = Color(0xFFE9EAEC)
val NightGhost = Color(0xFF4A4649)
val NightGridBorder = Color(0xFF6C676A)
val NightGridGuide = Color(0xFF373437)
val NightDiagramStroke = Color(0xFFA8AEB8)
val NightDriftOrange = Color(0xFFF0B357)

// Grade buttons
val GradeEasyContainer = Color(0xFFDCEDC8)
val GradeEasyContent = Color(0xFF1B5E20)
val GradeOkayContainer = Color(0xFFFFECB3)
val GradeOkayContent = Color(0xFF7A4F01)
val GradeHardContainer = Color(0xFFFFCDD2)
val GradeHardContent = Color(0xFF8E1616)

// Grade.AGAIN — a distinct red-ish pair, one step more alarming than Hard's
// pink (deeper container, near-maroon content) so the four grade buttons
// read as a worst-to-best ramp: Again -> Hard -> Good -> Easy.
val GradeAgainContainer = Color(0xFFF6B4B4)
val GradeAgainContent = Color(0xFF5C0A0A)

// Answer-feedback semantics (see FeedbackColors.kt). "Correct!" is green (not
// the red primary, which read like a mistake); a miss is a SOFT AMBER in
// low-stakes practice (the graded quiz keeps error-red). Each has a dark twin
// so the light-on-dark card grounds stay legible.
val FeedbackGreen = Color(0xFF256B29)
val FeedbackGreenDark = Color(0xFF7FD48A)
val FeedbackAmber = Color(0xFF8A5200)
val FeedbackAmberDark = Color(0xFFF0B357)

// The "How to remember" reveal chip: a calm teal (help/info), replacing the
// red primaryContainer so a correct reveal no longer looks like an error.
val HintTealContainer = Color(0xFFCFE8E9)
val OnHintTealContainer = Color(0xFF13494B)
val HintTealContainerDark = Color(0xFF204A4C)
val OnHintTealContainerDark = Color(0xFFA7DADC)

// Kanji-usage likelihood tag (KanjiInfo dialog): how often the kanji form is
// seen — green (usually kanji) / blue (mixed) / grey (usually kana). Each has a
// dark twin so the light-on-dark text stays legible (compat rule).
val UsageKanjiContainer = Color(0xFFCDEBD0)
val OnUsageKanjiContainer = Color(0xFF14401B)
val UsageKanjiContainerDark = Color(0xFF23492A)
val OnUsageKanjiContainerDark = Color(0xFFA6D8AC)

val UsageMixedContainer = Color(0xFFD6DBF3)
val OnUsageMixedContainer = Color(0xFF23305F)
val UsageMixedContainerDark = Color(0xFF33406E)
val OnUsageMixedContainerDark = Color(0xFFB9C3EE)

val UsageKanaContainer = Color(0xFFE2E1E5)
val OnUsageKanaContainer = Color(0xFF3D3E42)
val UsageKanaContainerDark = Color(0xFF3B3B40)
val OnUsageKanaContainerDark = Color(0xFFCAC9CE)
