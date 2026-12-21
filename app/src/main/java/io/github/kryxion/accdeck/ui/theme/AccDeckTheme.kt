package io.github.kryxion.accdeck.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.data.local.CustomPaletteColors

/**
 * 独立状态语义色（固定不随主题变化，严格对齐阶段 3A 原型 v2.2 规格）。
 */
@Immutable
data class StatusPalette(
    val fg: Color,
    val bg: Color,
    val liqBottom: Color,
    val liqTop: Color,
)

object AccDeckStatusColors {
    val Idle = StatusPalette(
        fg = Color(0xFF4B7E9E),
        bg = Color(0x3884B8D6),
        liqBottom = Color(0xFF9DC8E0),
        liqTop = Color(0xFFC2DFEE),
    )

    val Settling = StatusPalette(
        fg = Color(0xFFA36B37),
        bg = Color(0x3DE8B37A),
        liqBottom = Color(0xFFEAB987),
        liqTop = Color(0xFFF5D5B2),
    )

    val Charging = StatusPalette(
        fg = Color(0xFF498766),
        bg = Color(0x3D8AC6A4),
        liqBottom = Color(0xFF8EC9A8),
        liqTop = Color(0xFFB9E1CA),
    )

    val Discharging = StatusPalette(
        fg = Color(0xFF766987),
        bg = Color(0x38AEA2C0),
        liqBottom = Color(0xFFB8AEC9),
        liqTop = Color(0xFFD4CEE0),
    )

    val Anomaly = StatusPalette(
        fg = Color(0xFFD96C57),
        bg = Color(0x33FF9682),
        liqBottom = Color(0xFFFFB4A2),
        liqTop = Color(0xFFFFD3C8),
    )

    val Stopped = StatusPalette(
        fg = Color(0xFF6B7078),
        bg = Color(0x2E9BA3AE),
        liqBottom = Color(0xFFC3C8D0),
        liqTop = Color(0xFFDFE3E8),
    )
}

/**
 * AccDeck 可扩展语义设计令牌层。
 */
@Immutable
data class AccDeckColors(
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgSurfaceSoft: Color,
    val bgCapsule: Color,
    val bgCapsuleSolid: Color,
    val accentSoft: Color,
    val accentPrimary: Color,
    val accentStroke: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val shadowSoft: Color,
    val iconInactive: Color,
    val iconActiveStroke: Color,
    val iconStaticFill: Color,
    val tabHome: Color,
    val tabConfig: Color,
    val tabLogs: Color,
    val tabSettings: Color,
)

data class ThemeSpec(
    val id: String,
    val swatches: List<Color>,
    val colors: AccDeckColors,
)

object AccDeckThemeRegistry {
    const val THEME_PEACH = "peach"
    const val THEME_SAKURA = "sakura"
    const val THEME_CARAMEL = "caramel"
    const val THEME_DYNAMIC = "dynamic"
    const val THEME_CUSTOM = "custom"

    val QUICK_CYCLE_IDS = listOf(THEME_PEACH, THEME_SAKURA, THEME_CARAMEL)
    val ALL_THEME_IDS = listOf(THEME_PEACH, THEME_SAKURA, THEME_CARAMEL, THEME_DYNAMIC, THEME_CUSTOM)

    val Peach = ThemeSpec(
        id = THEME_PEACH,
        swatches = listOf(Color(0xFFFFF5E4), Color(0xFFFFE3E1), Color(0xFFFFD1D1), Color(0xFFFF9494)),
        colors = AccDeckColors(
            bgCanvas = Color(0xFFFFF5E4),
            bgSurface = Color(0xFFFFE3E1),
            bgSurfaceSoft = Color(0xFFFFFBF4),
            bgCapsule = Color(0xEBFFFBF4),
            bgCapsuleSolid = Color(0xFFFFFBF4),
            accentSoft = Color(0xFFFFD1D1),
            accentPrimary = Color(0xFFFF9494),
            accentStroke = Color(0xFFD6696C),
            onAccent = Color(0xFF4F2E30),
            textPrimary = Color(0xFF5C3D3E),
            textSecondary = Color(0xFF8E696A),
            textMuted = Color(0xFFB59595),
            divider = Color(0x1A5C3D3E),
            shadowSoft = Color(0x1F9E6666),
            iconInactive = Color(0xFFBCA4A4),
            iconActiveStroke = Color(0xFF5C3D3E),
            iconStaticFill = Color(0x8FFFD1D1),
            tabHome = Color(0xFFFF9494),
            tabConfig = Color(0xFFF2B485),
            tabLogs = Color(0xFF8CBCD8),
            tabSettings = Color(0xFFC89ED1),
        ),
    )

    val Sakura = ThemeSpec(
        id = THEME_SAKURA,
        swatches = listOf(Color(0xFFF9F5F6), Color(0xFFF8E8EE), Color(0xFFFDCEDF), Color(0xFFF2BED1)),
        colors = AccDeckColors(
            bgCanvas = Color(0xFFF9F5F6),
            bgSurface = Color(0xFFF8E8EE),
            bgSurfaceSoft = Color(0xFFFFFFFF),
            bgCapsule = Color(0xEBFFFDFE),
            bgCapsuleSolid = Color(0xFFFFFDFE),
            accentSoft = Color(0xFFFDCEDF),
            accentPrimary = Color(0xFFF2BED1),
            accentStroke = Color(0xFFC97595),
            onAccent = Color(0xFF5B3B47),
            textPrimary = Color(0xFF5B3B47),
            textSecondary = Color(0xFF8F6C7A),
            textMuted = Color(0xFFB59AA5),
            divider = Color(0x1A5B3B47),
            shadowSoft = Color(0x1F946076),
            iconInactive = Color(0xFFBFAAB2),
            iconActiveStroke = Color(0xFF5B3B47),
            iconStaticFill = Color(0x94FDCEDF),
            tabHome = Color(0xFFF2BED1),
            tabConfig = Color(0xFFF3C29F),
            tabLogs = Color(0xFF9BC3DF),
            tabSettings = Color(0xFFC9A8DE),
        ),
    )

    val Caramel = ThemeSpec(
        id = THEME_CARAMEL,
        swatches = listOf(Color(0xFFFFFBE9), Color(0xFFE3CAA5), Color(0xFFCEAB93), Color(0xFFAD8B73)),
        colors = AccDeckColors(
            bgCanvas = Color(0xFFFFFBE9),
            bgSurface = Color(0xFFEFE0C4),
            bgSurfaceSoft = Color(0xFFFFFDF5),
            bgCapsule = Color(0xEBFFFDF5),
            bgCapsuleSolid = Color(0xFFFFFDF5),
            accentSoft = Color(0xFFE3CAA5),
            accentPrimary = Color(0xFFCEAB93),
            accentStroke = Color(0xFFAD8B73),
            onAccent = Color(0xFF4A3324),
            textPrimary = Color(0xFF5D4332),
            textSecondary = Color(0xFF8F715C),
            textMuted = Color(0xFFB69D8B),
            divider = Color(0x1C5D4332),
            shadowSoft = Color(0x218A664C),
            iconInactive = Color(0xFFBEA898),
            iconActiveStroke = Color(0xFF5D4332),
            iconStaticFill = Color(0x8FE3CAA5),
            tabHome = Color(0xFFCEAB93),
            tabConfig = Color(0xFFDFBE8C),
            tabLogs = Color(0xFF9CBAC7),
            tabSettings = Color(0xFFBC9FA8),
        ),
    )

    /**
     * 按原型 `deriveSoftPalette` 精确算法从种子色或 4 色自定义色板派生柔和浅色语义色板。
     */
    fun deriveSoftPalette(
        seed: Color,
        customBg: Color? = null,
        customSurface: Color? = null,
        customAccent: Color? = null,
        customText: Color? = null,
    ): ThemeSpec {
        val bg = customBg ?: lerp(seed, Color.White, 0.88f)
        val surf = customSurface ?: lerp(seed, Color.White, 0.72f)
        val soft = lerp(customAccent ?: seed, Color.White, 0.48f)
        val acc = customAccent ?: seed
        val txt = customText ?: lerp(seed, Color(0xFF1F1B1C), 0.68f)
        val sub = lerp(txt, bg, 0.36f)
        val muted = lerp(txt, bg, 0.58f)
        val stroke = lerp(acc, Color(0xFF3A2C2E), 0.22f)
        val surfaceSoft = lerp(bg, Color.White, 0.62f)
        val capsuleSolid = lerp(bg, Color.White, 0.60f)
        val onAccent = lerp(txt, Color(0xFF181415), 0.22f)

        val colors = AccDeckColors(
            bgCanvas = bg,
            bgSurface = surf,
            bgSurfaceSoft = surfaceSoft,
            bgCapsule = capsuleSolid.copy(alpha = 0.92f),
            bgCapsuleSolid = capsuleSolid,
            accentSoft = soft,
            accentPrimary = acc,
            accentStroke = stroke,
            onAccent = onAccent,
            textPrimary = txt,
            textSecondary = sub,
            textMuted = muted,
            divider = txt.copy(alpha = 0.10f),
            shadowSoft = txt.copy(alpha = 0.12f),
            iconInactive = muted,
            iconActiveStroke = txt,
            iconStaticFill = soft.copy(alpha = 0.52f),
            tabHome = acc,
            tabConfig = lerp(acc, Color(0xFFF0B684), 0.45f),
            tabLogs = lerp(acc, Color(0xFF8CBAD6), 0.48f),
            tabSettings = lerp(acc, Color(0xFFC2A0D4), 0.48f),
        )
        return ThemeSpec(
            id = if (customBg != null) THEME_CUSTOM else THEME_DYNAMIC,
            swatches = listOf(bg, surf, soft, acc),
            colors = colors,
        )
    }

    fun resolve(
        themeId: String,
        dynamicSeed: Color = Color(0xFF84B8D6),
        customPalette: CustomPaletteColors = CustomPaletteColors(),
    ): ThemeSpec = when (themeId) {
        THEME_SAKURA -> Sakura
        THEME_CARAMEL -> Caramel
        THEME_DYNAMIC -> deriveSoftPalette(dynamicSeed)
        THEME_CUSTOM -> {
            val bg = parseHexColor(customPalette.bgHex, Color(0xFFF7F4FA))
            val surf = parseHexColor(customPalette.surfaceHex, Color(0xFFECE4F5))
            val acc = parseHexColor(customPalette.accentHex, Color(0xFFBFA5DC))
            val txt = parseHexColor(customPalette.textHex, Color(0xFF4C3E5C))
            deriveSoftPalette(
                seed = acc,
                customBg = bg,
                customSurface = surf,
                customAccent = acc,
                customText = txt,
            )
        }
        else -> Peach
    }

    fun nextQuickCycleThemeId(currentId: String): String {
        val idx = QUICK_CYCLE_IDS.indexOf(currentId)
        return QUICK_CYCLE_IDS[(idx + 1) % QUICK_CYCLE_IDS.size]
    }

    fun parseHexColor(hex: String, fallback: Color): Color {
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6) return fallback
        val parsed = cleaned.toLongOrNull(16) ?: return fallback
        return Color(0xFF000000L or parsed)
    }

    fun colorToHex(color: Color): String {
        val rgb = color.toArgb() and 0xFFFFFF
        return String.format(java.util.Locale.US, "#%06X", rgb)
    }
}

val LocalAccDeckColors = staticCompositionLocalOf { AccDeckThemeRegistry.Peach.colors }

val AccDeckMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
)

val AccDeckRoundedStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.ExtraBold,
    fontFeatureSettings = "tnum",
)

@Composable
fun rememberDynamicSeedColor(): Color {
    val context = LocalContext.current
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = dynamicLightColorScheme(context)
        // 对系统主色做柔和降饱和提亮，保持浅色治愈风不刺眼
        lerp(dyn.primary, Color(0xFFFDF8F4), 0.28f)
    } else {
        Color(0xFF84B8D6)
    }
}

@Composable
fun AccDeckTheme(
    themeId: String,
    customPalette: CustomPaletteColors = CustomPaletteColors(),
    content: @Composable () -> Unit,
) {
    val dynamicSeed = rememberDynamicSeedColor()
    val target = AccDeckThemeRegistry.resolve(themeId, dynamicSeed, customPalette).colors
    val animSpec = tween<Color>(durationMillis = 320)

    val animated = AccDeckColors(
        bgCanvas = animateColorAsState(target.bgCanvas, animSpec, label = "bgCanvas").value,
        bgSurface = animateColorAsState(target.bgSurface, animSpec, label = "bgSurface").value,
        bgSurfaceSoft = animateColorAsState(target.bgSurfaceSoft, animSpec, label = "bgSurfaceSoft").value,
        bgCapsule = animateColorAsState(target.bgCapsule, animSpec, label = "bgCapsule").value,
        bgCapsuleSolid = animateColorAsState(target.bgCapsuleSolid, animSpec, label = "bgCapsuleSolid").value,
        accentSoft = animateColorAsState(target.accentSoft, animSpec, label = "accentSoft").value,
        accentPrimary = animateColorAsState(target.accentPrimary, animSpec, label = "accentPrimary").value,
        accentStroke = animateColorAsState(target.accentStroke, animSpec, label = "accentStroke").value,
        onAccent = animateColorAsState(target.onAccent, animSpec, label = "onAccent").value,
        textPrimary = animateColorAsState(target.textPrimary, animSpec, label = "textPrimary").value,
        textSecondary = animateColorAsState(target.textSecondary, animSpec, label = "textSecondary").value,
        textMuted = animateColorAsState(target.textMuted, animSpec, label = "textMuted").value,
        divider = animateColorAsState(target.divider, animSpec, label = "divider").value,
        shadowSoft = animateColorAsState(target.shadowSoft, animSpec, label = "shadowSoft").value,
        iconInactive = animateColorAsState(target.iconInactive, animSpec, label = "iconInactive").value,
        iconActiveStroke = animateColorAsState(target.iconActiveStroke, animSpec, label = "iconActiveStroke").value,
        iconStaticFill = animateColorAsState(target.iconStaticFill, animSpec, label = "iconStaticFill").value,
        tabHome = animateColorAsState(target.tabHome, animSpec, label = "tabHome").value,
        tabConfig = animateColorAsState(target.tabConfig, animSpec, label = "tabConfig").value,
        tabLogs = animateColorAsState(target.tabLogs, animSpec, label = "tabLogs").value,
        tabSettings = animateColorAsState(target.tabSettings, animSpec, label = "tabSettings").value,
    )

    val materialScheme = lightColorScheme(
        primary = animated.accentPrimary,
        onPrimary = animated.onAccent,
        primaryContainer = animated.accentSoft,
        onPrimaryContainer = animated.textPrimary,
        secondary = animated.accentStroke,
        onSecondary = Color.White,
        background = animated.bgCanvas,
        onBackground = animated.textPrimary,
        surface = animated.bgSurfaceSoft,
        onSurface = animated.textPrimary,
        surfaceVariant = animated.bgSurface,
        onSurfaceVariant = animated.textSecondary,
        outline = animated.divider,
        error = AccDeckStatusColors.Anomaly.fg,
    )

    val typography = Typography(
        headlineMedium = AccDeckRoundedStyle.copy(fontSize = 21.sp, letterSpacing = (-0.4).sp),
        titleMedium = AccDeckRoundedStyle.copy(fontSize = 16.sp, letterSpacing = (-0.2).sp),
        titleSmall = AccDeckRoundedStyle.copy(fontSize = 14.sp),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 11.5.sp, lineHeight = 17.sp),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
    )

    CompositionLocalProvider(LocalAccDeckColors provides animated) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = typography,
            content = content,
        )
    }
}
