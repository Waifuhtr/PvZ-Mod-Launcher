package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.wszqkzqk.pvzportable.R
import io.github.wszqkzqk.pvzportable.modcore.PreflightReport
import io.github.wszqkzqk.pvzportable.modcore.PreflightSeverity

/**
 * Handcrafted PvZ wooden-plank framed card with dark mossy garden interior.
 */
@Composable
fun PvzWoodCard(
    modifier: Modifier = Modifier,
    borderColor: Color = PvzColors.WoodBorder,
    innerColor: Color = PvzColors.LawnCardBg,
    content: @Composable ColumnScope.() -> Unit
) {
    val outerShape = RoundedCornerShape(16.dp)
    val innerShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(
                Brush.verticalGradient(
                    listOf(PvzColors.WoodMid, PvzColors.WoodDark)
                )
            )
            .border(BorderStroke(1.5.dp, borderColor), outerShape)
            .padding(4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(innerShape)
                .background(innerColor)
                .border(BorderStroke(1.dp, PvzColors.StoneBorder.copy(alpha = 0.55f)), innerShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

/**
 * Subtle lawn-tinted card for secondary sections & mod rows.
 */
@Composable
fun PvzGardenCard(
    modifier: Modifier = Modifier,
    containerColor: Color = PvzColors.LawnCardBg,
    borderColor: Color = PvzColors.StoneBorder.copy(alpha = 0.65f),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

/**
 * Wooden sign title strip with decorative brass rivets.
 */
@Composable
fun PvzWoodPlankHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(PvzColors.WoodLight.copy(alpha = 0.85f), PvzColors.WoodMid, PvzColors.WoodDark)
                )
            )
            .border(BorderStroke(1.5.dp, PvzColors.WoodBorder), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(PvzColors.SunGold.copy(alpha = 0.85f))
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = PvzColors.ParchmentCream,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = PvzColors.ParchmentCream.copy(alpha = 0.82f),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(PvzColors.SunGold.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
fun PvzStatusPill(
    text: String,
    bgColor: Color,
    textColor: Color = Color.White,
    borderColor: Color? = null
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .then(
                if (borderColor != null) Modifier.border(BorderStroke(1.dp, borderColor), shape)
                else Modifier
            )
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Illustrated PvZ Backyard Hero Banner for Dashboard top.
 */
@Composable
fun PvzHeroBannerCard(
    profileName: String,
    loadedCount: Int,
    installedCount: Int,
    hasBaseAssets: Boolean
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(shape)
            .border(BorderStroke(2.dp, PvzColors.WoodBorder), shape)
    ) {
        Image(
            painter = painterResource(id = R.drawable.pvz_launcher_banner),
            contentDescription = "PvZ Bahçe Başlığı",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // Rich garden vignette for crisp text readability
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.14f),
                        0.45f to Color.Black.copy(alpha = 0.28f),
                        1.0f to Color(0xFF0A140C).copy(alpha = 0.92f)
                    )
                )
        )
        // Top-right base status pill
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
        ) {
            PvzStatusPill(
                text = if (hasBaseAssets) "✓ GOTY Hazır" else "⚠ main.pak Eksik",
                bgColor = if (hasBaseAssets) PvzColors.GrassDeep.copy(alpha = 0.92f) else PvzColors.DangerRed.copy(alpha = 0.92f),
                textColor = if (hasBaseAssets) PvzColors.ParchmentCream else Color.White,
                borderColor = if (hasBaseAssets) PvzColors.GrassBright else Color.White.copy(alpha = 0.6f)
            )
        }
        // Bottom-left emblem + title + profile summary
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.pvz_mod_badge),
                contentDescription = null,
                modifier = Modifier.size(54.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "PvZ-SMAPI Başlatıcı",
                    color = PvzColors.ParchmentCream,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PvzStatusPill(
                        text = profileName,
                        bgColor = PvzColors.WoodDark.copy(alpha = 0.9f),
                        textColor = PvzColors.SunGold,
                        borderColor = PvzColors.WoodBorder
                    )
                    PvzStatusPill(
                        text = "$loadedCount / $installedCount Mod",
                        bgColor = PvzColors.GrassDeep.copy(alpha = 0.9f),
                        textColor = Color(0xFFD5FBC9),
                        borderColor = PvzColors.GrassBright.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

/**
 * Custom PvZ lawn-and-sun progress bar (0..100%).
 */
@Composable
fun PvzProgressBar(
    percent: Int,
    hasError: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedFraction by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100)) / 100f,
        animationSpec = tween(durationMillis = 220),
        label = "pvzProgress"
    )
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .clip(shape)
            .background(PvzColors.WoodDark)
            .border(BorderStroke(2.dp, PvzColors.WoodBorder), shape)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0C150E))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction.coerceAtLeast(0.02f))
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.horizontalGradient(
                            if (hasError) listOf(PvzColors.DangerRed, PvzColors.WarningAmber)
                            else listOf(PvzColors.GrassDeep, PvzColors.GrassAction, PvzColors.GrassBright, PvzColors.SunGold)
                        )
                    )
            )
            Text(
                text = "%${percent.coerceIn(0, 100)}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

data class LaunchPreflightUiState(
    val active: Boolean = false,
    val running: Boolean = false,
    val percent: Int = 0,
    val stageTitle: String = "",
    val currentModName: String? = null,
    val logs: List<String> = emptyList(),
    val report: PreflightReport? = null,
    val safeMode: Boolean = false,
    val vanillaMode: Boolean = false
)

/**
 * Full-screen SMAPI-style Pre-Launch Mod Verification & Quarantine Screen.
 * Shows live % progress, "Şu modlar yükleniyor...", live colorized SMAPI checks,
 * and if any mod fails, pauses with full error breakdown + 1-tap quarantine launch!
 */
@Composable
fun PvzPreflightOverlayDialog(
    state: LaunchPreflightUiState,
    onContinueWithoutBrokenMods: (disableInProfile: Boolean) -> Unit,
    onShareLogsZip: () -> Unit,
    onCancel: () -> Unit
) {
    if (!state.active) return

    var persistDisableInProfile by remember { mutableStateOf(true) }
    val logListState = rememberLazyListState()
    LaunchedEffect(state.logs.size) {
        if (state.logs.isNotEmpty()) {
            logListState.animateScrollToItem(state.logs.lastIndex)
        }
    }

    val spin = rememberInfiniteTransition(label = "badgeSpin")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "badgeAngle"
    )

    val report = state.report
    val hasErrors = report?.hasErrors == true

    Dialog(
        onDismissRequest = { if (!state.running) onCancel() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !state.running,
            dismissOnClickOutside = false
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(id = R.drawable.pvz_night_lawn_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF071009).copy(alpha = 0.62f))
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PvzWoodCard(
                    borderColor = if (hasErrors) PvzColors.DangerRed else PvzColors.WoodBorder,
                    innerColor = PvzColors.DeepMossSurface.copy(alpha = 0.95f)
                ) {
                    // Header with animated PvZ gear-sun medallion
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.pvz_mod_badge),
                            contentDescription = null,
                            modifier = Modifier
                                .size(50.dp)
                                .rotate(if (state.running) angle else 0f)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    state.running -> "PvZ-SMAPI Modlar Yükleniyor"
                                    hasErrors -> "Bazı Modlarda Hatalar ile Karşılaşıldı"
                                    else -> "Tüm Modlar Doğrulandı!"
                                },
                                color = if (hasErrors) PvzColors.WarningAmber else PvzColors.SunGold,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = state.currentModName?.let { "Şu mod kontrol ediliyor: $it" }
                                    ?: state.stageTitle.ifBlank { "Hazırlanıyor..." },
                                color = PvzColors.ParchmentCream,
                                fontSize = 12.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    PvzProgressBar(percent = state.percent, hasError = hasErrors)

                    // Live SMAPI Terminal Output
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (hasErrors) 135.dp else 210.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF09110B))
                            .border(BorderStroke(1.dp, PvzColors.StoneBorder), RoundedCornerShape(10.dp))
                            .padding(8.dp)
                    ) {
                        LazyColumn(
                            state = logListState,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(state.logs) { line ->
                                val c = when {
                                    line.contains("[ERROR]") -> Color(0xFFFF7570)
                                    line.contains("[WARN]") -> PvzColors.SunGold
                                    line.contains("[OK]") -> PvzColors.GrassBright
                                    line.contains("[SMAPI]") -> Color(0xFF9BE7FF)
                                    else -> PvzColors.ParchmentCream.copy(alpha = 0.88f)
                                }
                                Text(
                                    text = line,
                                    color = c,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }

                    // Error Quarantine Report when broken mods are detected
                    if (!state.running && report != null && hasErrors) {
                        if (!report.baseAssetsOk) {
                            PvzGardenCard(
                                containerColor = PvzColors.DangerBg,
                                borderColor = PvzColors.DangerRed
                            ) {
                                Text(
                                    "Temel oyun dosyaları (main.pak + properties/) eksik! Ana sayfadan içe aktardıktan sonra tekrar deneyin.",
                                    color = Color(0xFFFFD6D4),
                                    fontSize = 12.5.sp
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = PvzColors.DangerRed, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "${report.failedMods.size} hatalı mod devre dışı bırakılacak • ${report.passedMods.size} sağlam mod hazır",
                                    color = PvzColors.ParchmentCream,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                            }

                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(155.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(report.failedMods) { item ->
                                    PvzGardenCard(
                                        containerColor = PvzColors.DangerBg,
                                        borderColor = PvzColors.DangerRed.copy(alpha = 0.75f)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "${item.modName} (v${item.version})",
                                                color = PvzColors.ParchmentCream,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            PvzStatusPill(
                                                text = "Devre Dışı",
                                                bgColor = PvzColors.DangerRed
                                            )
                                        }
                                        item.issues
                                            .filter { it.severity == PreflightSeverity.ERROR }
                                            .take(3)
                                            .forEach { issue ->
                                                Text(
                                                    text = "• [${issue.file}] ${issue.message}",
                                                    color = Color(0xFFFFD0CE),
                                                    fontSize = 11.5.sp,
                                                    lineHeight = 15.sp
                                                )
                                            }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = persistDisableInProfile,
                                    onCheckedChange = { persistDisableInProfile = it },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = PvzColors.GrassAction,
                                        checkmarkColor = Color.White
                                    )
                                )
                                Text(
                                    text = "Hatalı modları profilde de kalıcı olarak kapat",
                                    color = PvzColors.ParchmentCream,
                                    fontSize = 12.sp
                                )
                            }

                            Button(
                                onClick = { onContinueWithoutBrokenMods(persistDisableInProfile) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PvzColors.GrassAction,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Hatalıları Devre Dışı Bırakıp Başlat (${report.passedMods.size} Mod)",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onShareLogsZip,
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, PvzColors.WoodBorder)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Log ZIP Paylaş", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, PvzColors.StoneBorder)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("İptal", fontSize = 12.sp)
                            }
                        }
                    } else if (!state.running && report != null && !hasErrors) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PvzColors.GrassBright)
                            Text(
                                text = "Oyun başlatılıyor (${report.passedMods.size} mod aktif)...",
                                color = PvzColors.GrassBright,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        // Still validating
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = PvzColors.SunGold, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Modlar SMAPI denetiminden geçiriliyor, lütfen bekleyin...",
                                color = PvzColors.LeafMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
