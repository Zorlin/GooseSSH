package com.goosessh.app.ui.terminal

import android.content.Context
import android.graphics.Typeface

data class TerminalPalette(
    val id: String,
    val displayName: String,
    val background: Int,
    val foreground: Int,
    val ansi: IntArray,
)

data class TerminalFontOption(
    val id: String,
    val displayName: String,
    val assetPath: String,
)

private fun argb(value: Long): Int = value.toInt()

private fun palette(
    id: String,
    displayName: String,
    background: Long,
    foreground: Long,
    vararg ansi: Long,
): TerminalPalette = TerminalPalette(
    id = id,
    displayName = displayName,
    background = argb(background),
    foreground = argb(foreground),
    ansi = IntArray(16) { i -> argb(ansi.getOrElse(i) { if (i == 0) background else foreground }) },
)

val terminalPalettes: List<TerminalPalette> = listOf(
    palette(
        "dark", "Dark",
        0xFF0B0F14, 0xFFE6EDF3,
        0xFF0B0F14, 0xFFE5534B, 0xFF57AB5A, 0xFFC69026, 0xFF539BF5, 0xFFB083F0, 0xFF39C5CF, 0xFFE6EDF3,
        0xFF545D68, 0xFFFF7B72, 0xFF7EE787, 0xFFE3B341, 0xFF79C0FF, 0xFFD2A8FF, 0xFF56D4DD, 0xFFFFFFFF,
    ),
    palette(
        "light", "Light",
        0xFFFAFAFA, 0xFF1F2328,
        0xFF1F2328, 0xFFCF222E, 0xFF116329, 0xFF9A6700, 0xFF0969DA, 0xFF8250DF, 0xFF1B7C83, 0xFF6E7781,
        0xFF57606A, 0xFFA40E26, 0xFF1A7F37, 0xFF7D4E00, 0xFF218BFF, 0xFFA475F9, 0xFF3192AA, 0xFF8C959F,
    ),
    palette(
        "solarized_dark", "Solarized Dark",
        0xFF002B36, 0xFF839496,
        0xFF073642, 0xFFDC322F, 0xFF859900, 0xFFB58900, 0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
        0xFF002B36, 0xFFCB4B16, 0xFF586E75, 0xFF657B83, 0xFF839496, 0xFF6C71C4, 0xFF93A1A1, 0xFFFDF6E3,
    ),
    palette(
        "solarized_light", "Solarized Light",
        0xFFFDF6E3, 0xFF657B83,
        0xFF073642, 0xFFDC322F, 0xFF859900, 0xFFB58900, 0xFF268BD2, 0xFFD33682, 0xFF2AA198, 0xFFEEE8D5,
        0xFF002B36, 0xFFCB4B16, 0xFF586E75, 0xFF657B83, 0xFF839496, 0xFF6C71C4, 0xFF93A1A1, 0xFFFDF6E3,
    ),
    palette(
        "hacker_80s", "80's Hacker",
        0xFF000000, 0xFF33FF33,
        0xFF000000, 0xFF33FF33, 0xFF00FF66, 0xFF66FF33, 0xFF00CC44, 0xFF00FF99, 0xFF33FFAA, 0xFF99FF99,
        0xFF114411, 0xFF66FF66, 0xFF33FF99, 0xFF99FF33, 0xFF33CC66, 0xFF66FFCC, 0xFF66FFAA, 0xFFCCFFCC,
    ),
    palette(
        "monokai", "Monokai",
        0xFF272822, 0xFFF8F8F2,
        0xFF272822, 0xFFF92672, 0xFFA6E22E, 0xFFF4BF75, 0xFF66D9EF, 0xFFAE81FF, 0xFFA1EFE4, 0xFFF8F8F2,
        0xFF75715E, 0xFFF92672, 0xFFA6E22E, 0xFFF4BF75, 0xFF66D9EF, 0xFFAE81FF, 0xFFA1EFE4, 0xFFF9F8F5,
    ),
    palette(
        "tiger_orange", "Tiger Orange",
        0xFF1A0E00, 0xFFFFD9A0,
        0xFF2A1600, 0xFFE05D2B, 0xFFD99A2B, 0xFFF2B233, 0xFFC97B2A, 0xFFE06C2F, 0xFFF2C14E, 0xFFFFE6C2,
        0xFF5C3A1A, 0xFFFF7A3D, 0xFFE0B04A, 0xFFFFCC66, 0xFFE89A4A, 0xFFFF8C42, 0xFFFFD27A, 0xFFFFF2DE,
    ),
    palette(
        "tiger_black", "Tiger Black",
        0xFF050505, 0xFFFFE24C,
        0xFF111111, 0xFFFF5F56, 0xFFB8C94A, 0xFFFFE24C, 0xFFD5BA31, 0xFFF0D235, 0xFFE6C64A, 0xFFF5E7A8,
        0xFF3A3A3A, 0xFFFF7B72, 0xFFD5E36A, 0xFFFFFF7A, 0xFFF0D235, 0xFFFFEE96, 0xFFFFE24C, 0xFFFFFFD6,
    ),
    palette(
        "bifrost", "Bifrost",
        0xFF0B1026, 0xFFDCE6FF,
        0xFF0B1026, 0xFFFF6B8B, 0xFF6EE7B7, 0xFFFFD166, 0xFF7AA2F7, 0xFFC792EA, 0xFF7DCFFF, 0xFFDCE6FF,
        0xFF3B4472, 0xFFFF8FA8, 0xFF8FF0C8, 0xFFFFE08A, 0xFF9DB7FF, 0xFFD8B4FF, 0xFFA5E4FF, 0xFFFFFFFF,
    ),
)

fun paletteById(id: String): TerminalPalette = terminalPalettes.firstOrNull { it.id == id } ?: terminalPalettes.first()

val terminalFontOptions: List<TerminalFontOption> = listOf(
    TerminalFontOption("jetbrains", "JetBrains Mono", "fonts/JetBrains.Mono.Regular.Nerd.Font.Complete.Mono.ttf"),
    TerminalFontOption("cascadia", "Cascadia Code", "fonts/Caskaydia.Cove.Regular.Nerd.Font.Complete.Mono.otf"),
    TerminalFontOption("sauce", "Sauce Code Pro", "fonts/Sauce.Code.Pro.Nerd.Font.Complete.ttf"),
    TerminalFontOption("roboto", "Roboto Mono", "fonts/Roboto.Mono.Nerd.Font.Complete.Mono.ttf"),
    TerminalFontOption("fira", "Fira Code", "fonts/Fira.Code.Regular.Nerd.Font.Complete.ttf"),
    TerminalFontOption("inconsolata", "Inconsolata", "fonts/Inconsolata.Nerd.Font.Complete.Mono.otf"),
    TerminalFontOption("dyslexic", "Open Dyslexic", "fonts/OpenDyslexic.Regular.Nerd.Font.Complete.Mono.otf"),
    TerminalFontOption("droid", "Droid Sans Mono", "fonts/Droid.Sans.Mono.Nerd.Font.Complete.otf"),
)

fun terminalFontById(id: String): TerminalFontOption =
    terminalFontOptions.firstOrNull { it.id == id } ?: terminalFontOptions.first()

fun loadTerminalTypeface(context: Context, fontId: String): Typeface {
    val option = terminalFontById(fontId)
    return runCatching { Typeface.createFromAsset(context.assets, option.assetPath) }
        .getOrElse { Typeface.MONOSPACE }
}
