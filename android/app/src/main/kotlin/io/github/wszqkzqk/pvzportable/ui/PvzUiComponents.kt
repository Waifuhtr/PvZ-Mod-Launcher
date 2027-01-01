package io.github.wszqkzqk.pvzportable.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wszqkzqk.pvzportable.R
import io.github.wszqkzqk.pvzportable.game.PvzAssetKey
import io.github.wszqkzqk.pvzportable.game.PvzPakAssetCache

/**
 * Renders a real PvZ 1 Bitmap extracted on-device from `main.pak`, with clean vector fallback
 * before `main.pak` is imported.
 */
@Composable
fun PvzRealIcon(
    assetKey: PvzAssetKey,
    fallbackVector: ImageVector,
    fallbackTint: Color = PvzColors.InkOutline,
    modifier: Modifier = Modifier.size(34.dp),
    customBitmap: Bitmap? = null,
    contentDescription: String? = null
) {
    val bmp = customBitmap ?: PvzPakAssetCache.get(assetKey)
    if (bmp != null) {
        val img = remember(bmp) { bmp.asImageBitmap() }
        Image(
            bitmap = img,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Icon(
            imageVector = fallbackVector,
            contentDescription = contentDescription,
            tint = fallbackTint,
            modifier = modifier.padding(4.dp)
        )
    }
}

/**
 * Cartoon outlined/shadowed PvZ headline text (bright acid-lime or cream with crisp dark ink shadow).
 */
@Composable
fun PvzCarvedText(
    text: String,
    color: Color = PvzColors.AcidLime,
    outlineColor: Color = PvzColors.InkOutline,
    fontSize: TextUnit = 26.sp,
    fontWeight: FontWeight = FontWeight.Black,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    Box(modifier = modifier) {
        val offsets = listOf(
            Offset(-1.5f, -1.5f), Offset(1.5f, -1.5f),
            Offset(-1.5f, 1.5f), Offset(1.5f, 1.5f),
            Offset(0f, 2.5f)
        )
        for (o in offsets) {
            Text(
                text = text,
                color = outlineColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    start = (o.x.coerceAtLeast(0f)).dp,
                    top = (o.y.coerceAtLeast(0f)).dp
                )
            )
        }
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Full-bleed twilight backyard scenic background using real illustrated art
 * blended harmoniously with real `main.pak` night lawn texture when present.
 */
@Composable
fun PvzTwilightBackdrop(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize()) {
        Image(
            painter = painterResource(id = R.drawable.pvz_twilight_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // Subtle twilight readability glaze at very bottom so stone dock pops crisply
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to PvzColors.NightIndigo.copy(alpha = 0.12f),
                        0.55f to Color.Transparent,
                        1.0f to PvzColors.NightDim.copy(alpha = 0.42f)
                    )
                )
        )
    }
}

/**
 * Carved cracked grey gravestone arch header (Concept B top centerpiece):
 * - Top arch emblem (real PvZ Sunflower Trophy / Sunflower head)
 * - Glowing Acid-Lime `PvZ-SMAPI` carved title
 * - Authentic FlagMeter active-mods progress gauge with Brain/Flag icon
 */
@Composable
fun PvzGravestoneArchHeader(
    profileName: String,
    activeMods: Int,
    totalMods: Int,
    hasBaseAssets: Boolean,
    modifier: Modifier = Modifier
) {
    val archShape = RoundedCornerShape(topStart = 42.dp, topEnd = 42.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(10.dp, archShape)
            .clip(archShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF9EA4C0), PvzColors.StoneMid, PvzColors.StoneDark)
                )
            )
            .border(BorderStroke(3.dp, PvzColors.InkOutline), archShape)
    ) {
        // Subtle stone cracks & moss corner accents drawn with Canvas
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            // Top highlight bevel
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = Offset(w * 0.18f, 6f),
                end = Offset(w * 0.82f, 6f),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            // Left stone crack
            val crack1 = Path().apply {
                moveTo(w * 0.08f, h * 0.28f)
                lineTo(w * 0.14f, h * 0.37f)
                lineTo(w * 0.11f, h * 0.47f)
            }
            drawPath(crack1, PvzColors.InkOutline.copy(alpha = 0.45f), style = Stroke(width = 2.5f))
            // Right stone crack
            val crack2 = Path().apply {
                moveTo(w * 0.93f, h * 0.56f)
                lineTo(w * 0.86f, h * 0.62f)
                lineTo(w * 0.89f, h * 0.72f)
            }
            drawPath(crack2, PvzColors.InkOutline.copy(alpha = 0.45f), style = Stroke(width = 2.5f))
            // Creeping moss spots on shoulders
            drawCircle(PvzColors.MossGreen.copy(alpha = 0.85f), radius = 12f, center = Offset(w * 0.12f, h * 0.14f))
            drawCircle(PvzColors.AcidLimeDeep.copy(alpha = 0.85f), radius = 8f, center = Offset(w * 0.16f, h * 0.19f))
            drawCircle(PvzColors.MossGreen.copy(alpha = 0.85f), radius = 10f, center = Offset(w * 0.88f, h * 0.84f))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                val emblemBmp = PvzPakAssetCache.get(PvzAssetKey.SUNFLOWER_ICON)
                    ?: PvzPakAssetCache.get(PvzAssetKey.SUNFLOWER_TROPHY)
                if (emblemBmp != null) {
                    Image(
                        bitmap = remember(emblemBmp) { emblemBmp.asImageBitmap() },
                        contentDescription = null,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                PvzCarvedText(
                    text = "PvZ-SMAPI",
                    color = PvzColors.AcidLime,
                    fontSize = 27.sp
                )
            }

            // FlagMeter active mods bar + profile chip
            PvzFlagMeterBar(
                activeCount = activeMods,
                totalCount = totalMods.coerceAtLeast(1),
                profileName = profileName,
                hasBaseAssets = hasBaseAssets
            )
        }
    }
}

/**
 * Authentic PvZ FlagMeter bar showing active/total mods ratio with real Brain/Flag icon.
 */
@Composable
fun PvzFlagMeterBar(
    activeCount: Int,
    totalCount: Int,
    profileName: String,
    hasBaseAssets: Boolean
) {
    val ratio = (activeCount.toFloat() / totalCount.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PvzColors.StoneDeep)
            .border(BorderStroke(2.dp, PvzColors.InkOutline), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val flagBmp = PvzPakAssetCache.get(PvzAssetKey.BRAIN)
            ?: PvzPakAssetCache.get(PvzAssetKey.TROPHY)
        if (flagBmp != null) {
            Image(
                bitmap = remember(flagBmp) { flagBmp.asImageBitmap() },
                contentDescription = null,
                modifier = Modifier.size(22.dp)
            )
        }
        // Segmented green FlagMeter bar
        Box(
            modifier = Modifier
                .weight(1f)
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(PvzColors.InkOutline)
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceAtLeast(0.04f))
                    .fillMaxSize()
                    .clip(RoundedCornerShape(5.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(PvzColors.MossGreen, PvzColors.AcidLime)
                        )
                    )
            )
        }
        Text(
            text = "$activeCount/$totalCount AKTİF",
            color = PvzColors.StoneLightHighlight,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (hasBaseAssets) PvzColors.MoonTurquoiseDeep else PvzColors.DangerRed)
                .border(BorderStroke(1.2.dp, PvzColors.InkOutline), RoundedCornerShape(8.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
            Text(
                text = if (hasBaseAssets) profileName.take(12) else "PAK EKSİK",
                color = Color.White,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * Main Gravestone Body Container that holds carved light-stone plaques (Concept B).
 */
@Composable
fun PvzGravestoneBody(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(10.dp, shape)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(PvzColors.StoneMid, PvzColors.StoneDark, Color(0xFF595F7B))
                )
            )
            .border(BorderStroke(3.dp, PvzColors.InkOutline), shape)
            .padding(10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

/**
 * Carved light-stone plaque card (`#D9D9E6`) with dark cartoon ink outline, rivets,
 * and optional moonlight turquoise active rim — zero generic dark-green AI cards!
 */
@Composable
fun PvzStonePlaque(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    danger: Boolean = false,
    warning: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val bgBrush = when {
        danger -> Brush.verticalGradient(listOf(Color(0xFFFBE0DF), PvzColors.DangerBg))
        warning -> Brush.verticalGradient(listOf(Color(0xFFFFF4DC), PvzColors.WarningBg))
        highlighted -> Brush.verticalGradient(listOf(Color(0xFFF2F6FA), PvzColors.StoneLight))
        else -> Brush.verticalGradient(listOf(PvzColors.StoneLightHighlight, PvzColors.StoneLight, PvzColors.StoneLightShadow))
    }
    val rimColor = when {
        danger -> PvzColors.DangerRed
        warning -> PvzColors.WarningAmber
        highlighted -> PvzColors.MoonTurquoise
        else -> PvzColors.InkOutline
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(3.dp, shape)
            .clip(shape)
            .background(bgBrush)
            .border(BorderStroke(if (highlighted || danger) 2.5.dp else 2.dp, rimColor), shape)
    ) {
        // 4 subtle stone rivets + faint crack detail
        Canvas(modifier = Modifier.matchParentSize()) {
            val r = 3.2f
            val m = 9f
            val rivetColor = PvzColors.StoneDark.copy(alpha = 0.55f)
            drawCircle(rivetColor, r, Offset(m, m))
            drawCircle(rivetColor, r, Offset(size.width - m, m))
            drawCircle(rivetColor, r, Offset(m, size.height - m))
            drawCircle(rivetColor, r, Offset(size.width - m, size.height - m))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content
        )
    }
}

/**
 * Tactile glowing Moonlight-Turquoise Stone Checkbox matching Concept B reference
 * (uses real PvZ Options_Checkbox bitmap if preferred, enhanced with turquoise glow).
 */
@Composable
fun PvzStoneCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    size: Dp = 36.dp
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .size(size)
            .shadow(if (checked) 5.dp else 1.dp, shape)
            .clip(shape)
            .background(
                if (checked) {
                    Brush.verticalGradient(listOf(PvzColors.MoonTurquoise, PvzColors.MoonTurquoiseDeep))
                } else {
                    Brush.verticalGradient(listOf(PvzColors.StoneMid, PvzColors.StoneDark))
                }
            )
            .border(
                BorderStroke(2.2.dp, if (checked) PvzColors.InkOutline else PvzColors.StoneDeep),
                shape
            )
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Aktif",
                tint = Color.White,
                modifier = Modifier.size(size * 0.68f)
            )
        }
    }
}

/**
 * Iconic massive Gravestone "MODLU OYNA" CTA button (Concept B bottom slab with Acid-Lime lettering).
 */
@Composable
fun PvzGravestonePlayButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .shadow(8.dp, shape)
            .clip(shape)
            .background(
                if (enabled) {
                    Brush.verticalGradient(
                        listOf(Color(0xFF939AB7), PvzColors.StoneMid, PvzColors.StoneDeep)
                    )
                } else {
                    Brush.verticalGradient(listOf(Color(0xFF6B6E7D), Color(0xFF4F5261)))
                }
            )
            .border(BorderStroke(3.dp, PvzColors.InkOutline), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            // Top stone bevel highlight + moss corners
            drawLine(
                color = Color.White.copy(alpha = 0.28f),
                start = Offset(18f, 6f),
                end = Offset(size.width - 18f, 6f),
                strokeWidth = 3.5f,
                cap = StrokeCap.Round
            )
            drawCircle(PvzColors.MossGreen, 11f, Offset(16f, 12f))
            drawCircle(PvzColors.AcidLimeDeep, 7f, Offset(28f, 9f))
            drawCircle(PvzColors.MossGreen, 9f, Offset(size.width - 18f, size.height - 12f))
        }
        PvzCarvedText(
            text = text,
            color = if (enabled) PvzColors.AcidLime else PvzColors.StoneLightShadow,
            fontSize = 22.sp
        )
    }
}

/**
 * Compact carved stone secondary button (for Vanilya, Güvenli Mod, ZIP/APK, URL, etc.).
 */
@Composable
fun PvzStoneButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentLime: Boolean = false,
    accentDanger: Boolean = false,
    accentTurquoise: Boolean = false,
    leadingAsset: PvzAssetKey? = null,
    leadingVector: ImageVector? = null
) {
    val shape = RoundedCornerShape(12.dp)
    val bgBrush = when {
        !enabled -> Brush.verticalGradient(listOf(Color(0xFF7B7F94), Color(0xFF5F6378)))
        accentLime -> Brush.verticalGradient(listOf(PvzColors.AcidLime, PvzColors.AcidLimeDeep))
        accentDanger -> Brush.verticalGradient(listOf(Color(0xFFF05D56), PvzColors.DangerRed))
        accentTurquoise -> Brush.verticalGradient(listOf(PvzColors.MoonTurquoise, PvzColors.MoonTurquoiseDeep))
        else -> Brush.verticalGradient(listOf(PvzColors.StoneMid, PvzColors.StoneDark))
    }
    val textColor = when {
        !enabled -> Color(0xFFD0D2DC)
        accentLime || accentTurquoise -> PvzColors.InkOutline
        else -> Color.White
    }

    Row(
        modifier = modifier
            .height(44.dp)
            .shadow(3.dp, shape)
            .clip(shape)
            .background(bgBrush)
            .border(BorderStroke(2.dp, PvzColors.InkOutline), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingAsset != null && leadingVector != null) {
            PvzRealIcon(
                assetKey = leadingAsset,
                fallbackVector = leadingVector,
                fallbackTint = textColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(6.dp))
        } else if (leadingVector != null) {
            Icon(
                imageVector = leadingVector,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PvzStatusPill(
    text: String,
    bgColor: Color,
    textColor: Color = Color.White,
    borderColor: Color = PvzColors.InkOutline
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(BorderStroke(1.2.dp, borderColor), shape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

@Composable
fun pvzStoneTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = PvzColors.InkOutline,
    unfocusedTextColor = PvzColors.InkOutline,
    focusedContainerColor = PvzColors.StoneLightHighlight,
    unfocusedContainerColor = PvzColors.StoneLight,
    focusedBorderColor = PvzColors.MoonTurquoiseDeep,
    unfocusedBorderColor = PvzColors.InkOutline,
    focusedLabelColor = PvzColors.NightIndigo,
    unfocusedLabelColor = PvzColors.InkMuted,
    cursorColor = PvzColors.TwilightPurple
)

val PvzInkTextStyle = TextStyle(
    color = PvzColors.InkOutline,
    fontSize = 13.5.sp
)
