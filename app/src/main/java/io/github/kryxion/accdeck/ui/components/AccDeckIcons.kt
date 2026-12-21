package io.github.kryxion.accdeck.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors

private fun DrawScope.strokeStyle(width28: Float = 2.25f): Stroke =
    Stroke(
        width = size.minDimension * (width28 / 28f),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )

private fun DrawScope.s(v: Float): Float = size.minDimension * (v / 28f)

/**
 * 品牌锁图标：圆润电池 + 旁路分流波形（严格对应原型 viewBox="0 0 28 28"）。
 */
@Composable
fun BrandLockupIcon(modifier: Modifier = Modifier.size(22.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val rr = RoundRect(
            left = s(4f),
            top = s(7f),
            right = s(22f),
            bottom = s(21f),
            cornerRadius = CornerRadius(s(5.5f), s(5.5f)),
        )
        val rectPath = Path().apply { addRoundRect(rr) }
        drawPath(rectPath, color = colors.iconStaticFill)
        drawPath(rectPath, color = colors.accentStroke, style = strokeStyle(2.2f))

        drawLine(
            color = colors.accentStroke,
            start = Offset(s(24f), s(11.5f)),
            end = Offset(s(24f), s(16.5f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )

        val wave = Path().apply {
            moveTo(s(7.5f), s(14f))
            cubicTo(s(10.5f), s(14f), s(11f), s(10.5f), s(13f), s(10.5f))
            cubicTo(s(15f), s(10.5f), s(15.5f), s(17.5f), s(17.5f), s(17.5f))
            cubicTo(s(19.5f), s(17.5f), s(19.5f), s(14f), s(20.5f), s(14f))
        }
        drawPath(wave, color = colors.textPrimary, style = strokeStyle(2.1f))
    }
}

/**
 * 调色盘图标（首页右上角主题快切）。
 */
@Composable
fun PaletteIcon(tint: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier = modifier) {
        val outline = Path().apply {
            moveTo(s(14.2f), s(4.6f))
            cubicTo(s(8.7f), s(4.6f), s(4.4f), s(8.8f), s(4.4f), s(14.1f))
            cubicTo(s(4.4f), s(19.3f), s(8.5f), s(23.4f), s(13.7f), s(23.4f))
            cubicTo(s(15.4f), s(23.4f), s(16.6f), s(22.2f), s(16.6f), s(20.8f))
            cubicTo(s(16.6f), s(20.1f), s(16.3f), s(19.5f), s(16.0f), s(19.0f))
            cubicTo(s(15.7f), s(18.5f), s(16.1f), s(17.8f), s(16.8f), s(17.8f))
            lineTo(s(18.9f), s(17.8f))
            cubicTo(s(21.6f), s(17.8f), s(23.6f), s(15.8f), s(23.6f), s(13.2f))
            cubicTo(s(23.6f), s(8.3f), s(19.5f), s(4.6f), s(14.2f), s(4.6f))
            close()
        }
        drawPath(outline, color = tint, style = strokeStyle())
        drawCircle(tint, radius = s(1.35f), center = Offset(s(9.6f), s(12.2f)))
        drawCircle(tint, radius = s(1.35f), center = Offset(s(13.8f), s(9.4f)))
        drawCircle(tint, radius = s(1.35f), center = Offset(s(18.3f), s(11.6f)))
    }
}

/**
 * 编辑笔图标（首页整理 / 开关备注编辑）。
 */
@Composable
fun EditPenIcon(tint: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier = modifier) {
        val pen = Path().apply {
            moveTo(s(18.6f), s(5.8f))
            lineTo(s(22.2f), s(9.4f))
            cubicTo(s(22.9f), s(10.1f), s(22.9f), s(11.2f), s(22.2f), s(11.9f))
            lineTo(s(12.3f), s(21.8f))
            lineTo(s(6.4f), s(22.6f))
            lineTo(s(7.2f), s(16.7f))
            lineTo(s(17.1f), s(6.8f))
            cubicTo(s(17.8f), s(6.1f), s(18.2f), s(5.4f), s(18.6f), s(5.8f))
            close()
        }
        drawPath(pen, color = tint, style = strokeStyle())
        drawLine(
            color = tint,
            start = Offset(s(15.2f), s(8.7f)),
            end = Offset(s(19.8f), s(13.3f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )
    }
}

/**
 * 6 态状态胶囊图标：idle / settling / charging / discharging / stopped / anomaly。
 */
enum class StatusBadgeIconType { IDLE, SETTLING, CHARGING, DISCHARGING, STOPPED, ANOMALY }

@Composable
fun StatusBadgeIcon(
    type: StatusBadgeIconType,
    tint: Color,
    modifier: Modifier = Modifier.size(16.dp),
) {
    Canvas(modifier = modifier) {
        when (type) {
            StatusBadgeIconType.IDLE -> {
                val p = Path().apply {
                    moveTo(s(5f), s(14f))
                    cubicTo(s(9.5f), s(14f), s(10.5f), s(9.5f), s(14f), s(9.5f))
                    cubicTo(s(17.5f), s(9.5f), s(18.5f), s(18.5f), s(23f), s(18.5f))
                }
                drawPath(p, color = tint, style = strokeStyle())
                drawCircle(tint, radius = s(1.5f), center = Offset(s(23f), s(18.5f)))
            }
            StatusBadgeIconType.SETTLING -> {
                drawCircle(tint, radius = s(8.5f), center = Offset(s(14f), s(14f)), style = strokeStyle())
                val hands = Path().apply {
                    moveTo(s(14f), s(9.5f))
                    lineTo(s(14f), s(14.2f))
                    lineTo(s(17.2f), s(16f))
                }
                drawPath(hands, color = tint, style = strokeStyle())
            }
            StatusBadgeIconType.CHARGING -> {
                val bolt = Path().apply {
                    moveTo(s(15.8f), s(4.8f))
                    lineTo(s(8.5f), s(15f))
                    lineTo(s(14.5f), s(15f))
                    lineTo(s(12.4f), s(23.2f))
                    lineTo(s(19.8f), s(13f))
                    lineTo(s(13.8f), s(13f))
                    close()
                }
                drawPath(bolt, color = tint, style = strokeStyle())
            }
            StatusBadgeIconType.DISCHARGING -> {
                val rr = RoundRect(
                    left = s(5f),
                    top = s(8f),
                    right = s(21f),
                    bottom = s(20f),
                    cornerRadius = CornerRadius(s(4.5f), s(4.5f)),
                )
                drawPath(Path().apply { addRoundRect(rr) }, color = tint, style = strokeStyle())
                drawLine(
                    color = tint,
                    start = Offset(s(23.5f), s(12f)),
                    end = Offset(s(23.5f), s(16f)),
                    strokeWidth = s(2.25f),
                    cap = StrokeCap.Round,
                )
            }
            StatusBadgeIconType.STOPPED -> {
                drawCircle(tint, radius = s(8.5f), center = Offset(s(14f), s(14f)), style = strokeStyle())
                drawLine(
                    color = tint,
                    start = Offset(s(11.4f), s(10.6f)),
                    end = Offset(s(11.4f), s(17.4f)),
                    strokeWidth = s(2.35f),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(s(16.6f), s(10.6f)),
                    end = Offset(s(16.6f), s(17.4f)),
                    strokeWidth = s(2.35f),
                    cap = StrokeCap.Round,
                )
            }
            StatusBadgeIconType.ANOMALY -> {
                val tri = Path().apply {
                    moveTo(s(14f), s(5.2f))
                    lineTo(s(23f), s(20.8f))
                    cubicTo(s(23.6f), s(21.8f), s(22.9f), s(23f), s(21.7f), s(23f))
                    lineTo(s(6.3f), s(23f))
                    cubicTo(s(5.1f), s(23f), s(4.4f), s(21.8f), s(5f), s(20.8f))
                    close()
                }
                drawPath(tri, color = tint, style = strokeStyle())
                drawLine(
                    color = tint,
                    start = Offset(s(14f), s(11.2f)),
                    end = Offset(s(14f), s(15.4f)),
                    strokeWidth = s(2.25f),
                    cap = StrokeCap.Round,
                )
                drawCircle(tint, radius = s(1.1f), center = Offset(s(14f), s(19f)))
            }
        }
    }
}

/**
 * 遥测三指标小图标：电流 / 电压 / 温度。
 */
@Composable
fun TelemetryCurrentIcon(modifier: Modifier = Modifier.size(16.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val bolt = Path().apply {
            moveTo(s(15.8f), s(4.5f))
            lineTo(s(8.2f), s(15.2f))
            lineTo(s(14.5f), s(15.2f))
            lineTo(s(12.4f), s(23.5f))
            lineTo(s(20.2f), s(12.8f))
            lineTo(s(13.8f), s(12.8f))
            close()
        }
        drawPath(bolt, color = colors.iconStaticFill)
        drawPath(bolt, color = colors.accentStroke, style = strokeStyle(2.2f))
    }
}

@Composable
fun TelemetryVoltageIcon(modifier: Modifier = Modifier.size(16.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        drawCircle(colors.iconStaticFill, radius = s(9.2f), center = Offset(s(14f), s(14f)))
        drawCircle(colors.accentStroke, radius = s(9.2f), center = Offset(s(14f), s(14f)), style = strokeStyle(2.2f))
        val vPath = Path().apply {
            moveTo(s(10.5f), s(11.2f))
            lineTo(s(14f), s(18f))
            lineTo(s(17.5f), s(11.2f))
        }
        drawPath(vPath, color = colors.textPrimary, style = strokeStyle(2.1f))
    }
}

@Composable
fun TelemetryTempIcon(modifier: Modifier = Modifier.size(16.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val body = Path().apply {
            moveTo(s(11.5f), s(6.5f))
            cubicTo(s(11.5f), s(5f), s(12.6f), s(4f), s(14f), s(4f))
            cubicTo(s(15.4f), s(4f), s(16.5f), s(5f), s(16.5f), s(6.5f))
            lineTo(s(16.5f), s(15.2f))
            cubicTo(s(18.1f), s(16.2f), s(19f), s(17.8f), s(19f), s(19.6f))
            cubicTo(s(19f), s(22.3f), s(16.8f), s(24.4f), s(14f), s(24.4f))
            cubicTo(s(11.2f), s(24.4f), s(9f), s(22.3f), s(9f), s(19.6f))
            cubicTo(s(9f), s(17.8f), s(9.9f), s(16.2f), s(11.5f), s(15.2f))
            close()
        }
        drawPath(body, color = colors.iconStaticFill)
        drawPath(body, color = colors.accentStroke, style = strokeStyle(2.2f))
        drawCircle(colors.accentStroke, radius = s(2f), center = Offset(s(14f), s(19.5f)))
    }
}

/**
 * 单次充至标题图标。
 */
@Composable
fun QuickOnceBatteryIcon(modifier: Modifier = Modifier.size(20.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val rr = RoundRect(
            left = s(4.5f),
            top = s(6.5f),
            right = s(23.5f),
            bottom = s(21.5f),
            cornerRadius = CornerRadius(s(6.5f), s(6.5f)),
        )
        val p = Path().apply { addRoundRect(rr) }
        drawPath(p, color = colors.iconStaticFill)
        drawPath(p, color = colors.accentStroke, style = strokeStyle(2.2f))

        val bolt = Path().apply {
            moveTo(s(14.5f), s(10.2f))
            lineTo(s(11.4f), s(14.4f))
            lineTo(s(14.3f), s(14.4f))
            lineTo(s(13.4f), s(17.9f))
            lineTo(s(16.7f), s(13.7f))
            lineTo(s(13.8f), s(13.7f))
            close()
        }
        drawPath(bolt, color = colors.accentStroke)
    }
}

/**
 * 盾牌勾选图标（单开关安全测试）。
 */
@Composable
fun ShieldCheckIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val shield = Path().apply {
            moveTo(s(14f), s(4.5f))
            lineTo(s(22f), s(7.8f))
            lineTo(s(22f), s(14.2f))
            cubicTo(s(22f), s(19.2f), s(18.6f), s(22.8f), s(14f), s(24.4f))
            cubicTo(s(9.4f), s(22.8f), s(6f), s(19.2f), s(6f), s(14.2f))
            lineTo(s(6f), s(7.8f))
            close()
        }
        drawPath(shield, color = tint, style = strokeStyle())
        val chk = Path().apply {
            moveTo(s(10.8f), s(14.4f))
            lineTo(s(13.1f), s(16.7f))
            lineTo(s(17.6f), s(11.8f))
        }
        drawPath(chk, color = tint, style = strokeStyle())
    }
}

@Composable
fun CheckMarkIcon(tint: Color, modifier: Modifier = Modifier.size(12.dp)) {
    Canvas(modifier = modifier) {
        val chk = Path().apply {
            moveTo(s(7f), s(14.5f))
            lineTo(s(12f), s(19.5f))
            lineTo(s(21f), s(9.5f))
        }
        drawPath(chk, color = tint, style = strokeStyle(3.2f))
    }
}

@Composable
fun ChevronDownIcon(tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val p = Path().apply {
            moveTo(s(8f), s(11.5f))
            lineTo(s(14f), s(17.5f))
            lineTo(s(20f), s(11.5f))
        }
        drawPath(p, color = tint, style = strokeStyle())
    }
}

@Composable
fun ExternalLinkArrowIcon(tint: Color, modifier: Modifier = Modifier.size(12.dp)) {
    Canvas(modifier = modifier) {
        val p = Path().apply {
            moveTo(s(9f), s(19f))
            lineTo(s(19f), s(9f))
            moveTo(s(11f), s(9f))
            lineTo(s(19f), s(9f))
            lineTo(s(19f), s(17f))
        }
        drawPath(p, color = tint, style = strokeStyle())
    }
}

/**
 * 引导异常态 3 个大号手绘图标。
 */
@Composable
fun GateRootIcon(modifier: Modifier = Modifier.size(34.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val shield = Path().apply {
            moveTo(s(14f), s(4.5f))
            lineTo(s(22f), s(7.8f))
            lineTo(s(22f), s(14.2f))
            cubicTo(s(22f), s(19.2f), s(18.6f), s(22.8f), s(14f), s(24.4f))
            cubicTo(s(9.4f), s(22.8f), s(6f), s(19.2f), s(6f), s(14.2f))
            lineTo(s(6f), s(7.8f))
            close()
        }
        drawPath(shield, color = colors.iconStaticFill)
        drawPath(shield, color = colors.accentStroke, style = strokeStyle(2.2f))
        drawCircle(colors.textPrimary, radius = s(2.2f), center = Offset(s(14f), s(13.2f)), style = strokeStyle())
        drawLine(
            color = colors.textPrimary,
            start = Offset(s(14f), s(15.4f)),
            end = Offset(s(14f), s(18.4f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun GateNoAccIcon(modifier: Modifier = Modifier.size(34.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        val rr = RoundRect(
            left = s(5f),
            top = s(7f),
            right = s(23f),
            bottom = s(21f),
            cornerRadius = CornerRadius(s(5.5f), s(5.5f)),
        )
        val p = Path().apply { addRoundRect(rr) }
        drawPath(p, color = colors.iconStaticFill)
        drawPath(p, color = colors.accentStroke, style = strokeStyle(2.2f))
        drawLine(
            color = colors.textPrimary,
            start = Offset(s(11f), s(14f)),
            end = Offset(s(17f), s(14f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = colors.textPrimary,
            start = Offset(s(14f), s(11f)),
            end = Offset(s(14f), s(17f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun GateLowAccIcon(modifier: Modifier = Modifier.size(34.dp)) {
    val colors = LocalAccDeckColors.current
    Canvas(modifier = modifier) {
        drawCircle(colors.iconStaticFill, radius = s(9.2f), center = Offset(s(14f), s(14f)))
        drawCircle(colors.accentStroke, radius = s(9.2f), center = Offset(s(14f), s(14f)), style = strokeStyle(2.2f))
        drawLine(
            color = colors.textPrimary,
            start = Offset(s(14f), s(18.2f)),
            end = Offset(s(14f), s(9.8f)),
            strokeWidth = s(2.25f),
            cap = StrokeCap.Round,
        )
        val arrow = Path().apply {
            moveTo(s(10.5f), s(13.2f))
            lineTo(s(14f), s(9.6f))
            lineTo(s(17.5f), s(13.2f))
        }
        drawPath(arrow, color = colors.textPrimary, style = strokeStyle())
    }
}

/**
 * 底部悬浮胶囊 4 个手绘 Tab 图标（支持液滴落地后从下向上 0..1 内部满填）。
 */
enum class AccDeckNavTab { HOME, CONFIG, LOGS, SETTINGS }

@Composable
fun NavTabHandDrawnIcon(
    tab: AccDeckNavTab,
    fillProgress: Float,
    strokeColor: Color,
    fillColor: Color,
    gearCenterCutColor: Color,
    iconSize: Dp = 26.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(iconSize)) {
        val clampedFill = fillProgress.coerceIn(0f, 1f)
        val fillTop = size.height * (1f - clampedFill)

        when (tab) {
            AccDeckNavTab.HOME -> {
                val house = Path().apply {
                    moveTo(s(5.5f), s(13.4f))
                    cubicTo(s(5.5f), s(11.6f), s(11.2f), s(6f), s(14f), s(6f))
                    cubicTo(s(16.8f), s(6f), s(22.5f), s(11.6f), s(22.5f), s(13.4f))
                    lineTo(s(22.5f), s(19.3f))
                    cubicTo(s(22.5f), s(21.4f), s(20.9f), s(22.6f), s(18.8f), s(22.6f))
                    lineTo(s(9.2f), s(22.6f))
                    cubicTo(s(7.1f), s(22.6f), s(5.5f), s(21.4f), s(5.5f), s(19.3f))
                    close()
                }
                if (clampedFill > 0.01f) {
                    clipPath(house) {
                        drawRect(
                            color = fillColor.copy(alpha = 0.96f),
                            topLeft = Offset(0f, fillTop),
                            size = Size(size.width, size.height - fillTop),
                        )
                    }
                }
                drawPath(house, color = strokeColor, style = strokeStyle(2.2f))
                drawLine(
                    color = strokeColor,
                    start = Offset(s(12.2f), s(17.8f)),
                    end = Offset(s(15.8f), s(17.8f)),
                    strokeWidth = s(2.2f),
                    cap = StrokeCap.Round,
                )
            }

            AccDeckNavTab.CONFIG -> {
                val knobsClip = Path().apply {
                    addOval(Rect(center = Offset(s(17.6f), s(9.4f)), radius = s(4.1f)))
                    addOval(Rect(center = Offset(s(10.4f), s(18.6f)), radius = s(4.1f)))
                }
                if (clampedFill > 0.01f) {
                    clipPath(knobsClip) {
                        drawRect(
                            color = fillColor.copy(alpha = 0.96f),
                            topLeft = Offset(0f, fillTop),
                            size = Size(size.width, size.height - fillTop),
                        )
                    }
                }
                drawLine(strokeColor, Offset(s(4.5f), s(9.4f)), Offset(s(13.4f), s(9.4f)), s(2.2f), StrokeCap.Round)
                drawLine(strokeColor, Offset(s(21.8f), s(9.4f)), Offset(s(23.5f), s(9.4f)), s(2.2f), StrokeCap.Round)
                drawCircle(strokeColor, radius = s(4.1f), center = Offset(s(17.6f), s(9.4f)), style = strokeStyle(2.2f))

                drawLine(strokeColor, Offset(s(4.5f), s(18.6f)), Offset(s(6.2f), s(18.6f)), s(2.2f), StrokeCap.Round)
                drawLine(strokeColor, Offset(s(14.6f), s(18.6f)), Offset(s(23.5f), s(18.6f)), s(2.2f), StrokeCap.Round)
                drawCircle(strokeColor, radius = s(4.1f), center = Offset(s(10.4f), s(18.6f)), style = strokeStyle(2.2f))
            }

            AccDeckNavTab.LOGS -> {
                val logsClip = Path().apply {
                    addOval(Rect(center = Offset(s(6.6f), s(8.0f)), radius = s(2.4f)))
                    addOval(Rect(center = Offset(s(6.6f), s(14.0f)), radius = s(2.4f)))
                    addOval(Rect(center = Offset(s(6.6f), s(20.0f)), radius = s(2.4f)))
                    addRoundRect(RoundRect(s(12.0f), s(6.1f), s(23.5f), s(9.9f), CornerRadius(s(1.9f), s(1.9f))))
                    addRoundRect(RoundRect(s(12.0f), s(12.1f), s(21.4f), s(15.9f), CornerRadius(s(1.9f), s(1.9f))))
                    addRoundRect(RoundRect(s(12.0f), s(18.1f), s(22.8f), s(21.9f), CornerRadius(s(1.9f), s(1.9f))))
                }
                if (clampedFill > 0.01f) {
                    clipPath(logsClip) {
                        drawRect(
                            color = fillColor.copy(alpha = 0.96f),
                            topLeft = Offset(0f, fillTop),
                            size = Size(size.width, size.height - fillTop),
                        )
                    }
                }
                val dotStroke = strokeStyle(2.2f)
                drawCircle(strokeColor, radius = s(2.3f), center = Offset(s(6.6f), s(8.0f)), style = dotStroke)
                drawCircle(strokeColor, radius = s(2.3f), center = Offset(s(6.6f), s(14.0f)), style = dotStroke)
                drawCircle(strokeColor, radius = s(2.3f), center = Offset(s(6.6f), s(20.0f)), style = dotStroke)

                val barStroke = strokeStyle(2.0f)
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(s(12.0f), s(6.2f)),
                    size = Size(s(11.4f), s(3.6f)),
                    cornerRadius = CornerRadius(s(1.8f), s(1.8f)),
                    style = barStroke,
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(s(12.0f), s(12.2f)),
                    size = Size(s(9.3f), s(3.6f)),
                    cornerRadius = CornerRadius(s(1.8f), s(1.8f)),
                    style = barStroke,
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(s(12.0f), s(18.2f)),
                    size = Size(s(10.7f), s(3.6f)),
                    cornerRadius = CornerRadius(s(1.8f), s(1.8f)),
                    style = barStroke,
                )
            }

            AccDeckNavTab.SETTINGS -> {
                val gear = Path().apply {
                    moveTo(s(11.8f), s(5.9f))
                    quadraticTo(s(14.0f), s(2.6f), s(16.2f), s(5.9f))
                    quadraticTo(s(17.2f), s(8.5f), s(19.9f), s(8.1f))
                    quadraticTo(s(23.9f), s(8.3f), s(22.1f), s(11.8f))
                    quadraticTo(s(20.3f), s(14.0f), s(22.1f), s(16.2f))
                    quadraticTo(s(23.9f), s(19.7f), s(19.9f), s(19.9f))
                    quadraticTo(s(17.2f), s(19.5f), s(16.2f), s(22.1f))
                    quadraticTo(s(14.0f), s(25.4f), s(11.8f), s(22.1f))
                    quadraticTo(s(10.8f), s(19.5f), s(8.1f), s(19.9f))
                    quadraticTo(s(4.1f), s(19.7f), s(5.9f), s(16.2f))
                    quadraticTo(s(7.7f), s(14.0f), s(5.9f), s(11.8f))
                    quadraticTo(s(4.1f), s(8.3f), s(8.1f), s(8.1f))
                    quadraticTo(s(10.8f), s(8.5f), s(11.8f), s(5.9f))
                    close()
                }
                if (clampedFill > 0.01f) {
                    clipPath(gear) {
                        drawRect(
                            color = fillColor.copy(alpha = 0.96f),
                            topLeft = Offset(0f, fillTop),
                            size = Size(size.width, size.height - fillTop),
                        )
                    }
                }
                drawPath(gear, color = strokeColor, style = strokeStyle(2.2f))
                drawCircle(gearCenterCutColor, radius = s(3.3f), center = Offset(s(14f), s(14f)))
                drawCircle(strokeColor, radius = s(3.3f), center = Offset(s(14f), s(14f)), style = strokeStyle(2.2f))
            }
        }
    }
}
