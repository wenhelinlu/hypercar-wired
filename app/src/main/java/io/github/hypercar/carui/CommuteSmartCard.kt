package io.github.hypercar.carui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val CommuteCardShape = RoundedCornerShape(18.dp)
private val CommuteDateFormat = DateTimeFormatter.ofPattern("MM月dd日")
private val ClockHourMinFormat = DateTimeFormatter.ofPattern("HH:mm")
private val ClockSecFormat = DateTimeFormatter.ofPattern("ss")
private val ClockFullDateFormat = DateTimeFormatter.ofPattern("yyyy年MM月dd日")

/**
 * Multi-page container for the right home card (Music <-> Smart Commute <-> Big Clock).
 * Supports directional vertical swipe gestures and a compact top-right 3-tab switcher pill.
 */
@Composable
internal fun RightCardDeck(
    page: RightCardPage,
    onPageChange: (RightCardPage) -> Unit,
    switcherVisible: Boolean,
    modifier: Modifier,
    musicContent: @Composable (Modifier) -> Unit,
    commuteContent: @Composable (Modifier) -> Unit,
    clockContent: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val dragThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }
    val dark = CarDark

    val dragModifier = if (switcherVisible) {
        Modifier.pointerInput(page, switcherVisible, dragThresholdPx) {
            var totalDy = 0f
            detectVerticalDragGestures(
                onDragStart = { totalDy = 0f },
                onDragCancel = { totalDy = 0f },
                onDragEnd = {
                    CommuteCardPolicy.pageFromVerticalDrag(page, totalDy, dragThresholdPx)
                        ?.let(onPageChange)
                    totalDy = 0f
                },
            ) { _, dragAmount ->
                totalDy += dragAmount
            }
        }
    } else {
        Modifier
    }

    Box(modifier.then(dragModifier)) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val upward = targetState.ordinal > initialState.ordinal ||
                    (initialState == RightCardPage.CLOCK && targetState == RightCardPage.MUSIC)
                (fadeIn(tween(220)) + slideInVertically(tween(220)) { h ->
                    if (upward) h / 12 else -h / 12
                }) togetherWith (fadeOut(tween(180)) + slideOutVertically(tween(180)) { h ->
                    if (upward) -h / 14 else h / 14
                })
            },
            label = "right-card-deck",
        ) { activePage ->
            when (activePage) {
                RightCardPage.MUSIC -> musicContent(Modifier.fillMaxSize())
                RightCardPage.COMMUTE -> commuteContent(Modifier.fillMaxSize())
                RightCardPage.CLOCK -> clockContent(Modifier.fillMaxSize())
            }
        }

        if (switcherVisible) {
            val pillBg = if (dark) Color(0x991C1C1E) else Color(0xCCFFFFFF)
            val pillBorder = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = 14.dp)
                    .clip(CircleShape)
                    .background(pillBg)
                    .border(1.dp, pillBorder, CircleShape)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DeckSwitchTab(
                    icon = Icons.Rounded.MusicNote,
                    contentDescription = "音乐",
                    selected = page == RightCardPage.MUSIC,
                    dark = dark,
                    onClick = { onPageChange(RightCardPage.MUSIC) },
                )
                DeckSwitchTab(
                    icon = Icons.Rounded.Explore,
                    contentDescription = "通勤",
                    selected = page == RightCardPage.COMMUTE,
                    dark = dark,
                    onClick = { onPageChange(RightCardPage.COMMUTE) },
                )
                DeckSwitchTab(
                    icon = Icons.Rounded.Schedule,
                    contentDescription = "时钟",
                    selected = page == RightCardPage.CLOCK,
                    dark = dark,
                    onClick = { onPageChange(RightCardPage.CLOCK) },
                )
            }
        }
    }
}

@Composable
private fun DeckSwitchTab(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val activeBg = if (dark) CarAccent else Color(0xFF007AFF)
    val inactiveTint = if (dark) Color.White.copy(alpha = 0.65f) else Color(0xFF55555A)
    Box(
        modifier = Modifier
            .size(width = 30.dp, height = 26.dp)
            .clip(CircleShape)
            .background(if (selected) activeBg else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) Color.White else inactiveTint,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
internal fun CommuteSmartCard(
    modifier: Modifier,
    blocked: Boolean,
    navActive: Boolean,
    onOpenMap: () -> Unit,
    onShortcut: (CommuteTarget) -> Unit,
) {
    val dark = CarDark
    val ink = if (dark) Color(0xFFF7F7FC) else Color(0xFF1C1C1E)
    val sub = if (dark) Color(0xFFAEAEB2) else Color(0xFF636366)
    val cardBg = if (dark) Color(0xEB1C1C1E) else Color(0xF2FFFFFF)
    val tileBg = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.045f)
    val tileBorder = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)

    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            now = LocalDateTime.now()
        }
    }
    var pendingTarget by remember { mutableStateOf<CommuteTarget?>(null) }
    LaunchedEffect(pendingTarget) {
        if (pendingTarget != null) {
            delay(1_200L)
            pendingTarget = null
        }
    }

    val isWeekend = now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY
    val rec = CommuteCardPolicy.recommendForHour(now.hour, isWeekend)
    val dateText = remember(now.toLocalDate()) { now.format(CommuteDateFormat) }
    val homePlace = CarUiSettings.homePlace
    val workPlace = CarUiSettings.workPlace

    fun subtitleFor(target: CommuteTarget): String {
        val place = if (target == CommuteTarget.HOME) homePlace else workPlace
        return when {
            place.name.isNotBlank() -> place.name
            place.hasCoordinates -> "已保存常用坐标"
            else -> "手机设置可录入地址"
        }
    }

    fun trigger(target: CommuteTarget) {
        if (blocked) return
        pendingTarget = target
        onShortcut(target)
    }

    Box(
        modifier
            .graphicsLayer {
                shadowElevation = 8f
                shape = CommuteCardShape
                clip = true
            }
            .background(cardBg, CommuteCardShape)
            .border(
                1.dp,
                if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.05f),
                CommuteCardShape,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 108.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(CarAccent.copy(alpha = if (dark) 0.24f else 0.13f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = rec.badgeText,
                            color = CarAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = dateText,
                        color = sub,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = rec.greeting,
                    color = ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.05f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CommutePrimaryButton(
                    target = rec.primary,
                    subtitle = subtitleFor(rec.primary),
                    recommended = true,
                    opening = pendingTarget == rec.primary,
                    enabled = !blocked,
                    dark = dark,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onClick = { trigger(rec.primary) },
                )
                CommutePrimaryButton(
                    target = rec.secondary,
                    subtitle = subtitleFor(rec.secondary),
                    recommended = false,
                    opening = pendingTarget == rec.secondary,
                    enabled = !blocked,
                    dark = dark,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onClick = { trigger(rec.secondary) },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CommutePoiTile(
                        target = CommuteTarget.GAS,
                        icon = Icons.Rounded.LocalGasStation,
                        tint = Color(0xFFFF9F0A),
                        opening = pendingTarget == CommuteTarget.GAS,
                        enabled = !blocked,
                        bg = tileBg,
                        border = tileBorder,
                        ink = ink,
                        sub = sub,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { trigger(CommuteTarget.GAS) },
                    )
                    CommutePoiTile(
                        target = CommuteTarget.CHARGING,
                        icon = Icons.Rounded.EvStation,
                        tint = Color(0xFF30D158),
                        opening = pendingTarget == CommuteTarget.CHARGING,
                        enabled = !blocked,
                        bg = tileBg,
                        border = tileBorder,
                        ink = ink,
                        sub = sub,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { trigger(CommuteTarget.CHARGING) },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CommutePoiTile(
                        target = CommuteTarget.PARKING,
                        icon = Icons.Rounded.LocalParking,
                        tint = Color(0xFF0A84FF),
                        opening = pendingTarget == CommuteTarget.PARKING,
                        enabled = !blocked,
                        bg = tileBg,
                        border = tileBorder,
                        ink = ink,
                        sub = sub,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { trigger(CommuteTarget.PARKING) },
                    )
                    CommutePoiTile(
                        target = CommuteTarget.FOOD,
                        icon = Icons.Rounded.Restaurant,
                        tint = Color(0xFFFF6961),
                        opening = pendingTarget == CommuteTarget.FOOD,
                        enabled = !blocked,
                        bg = tileBg,
                        border = tileBorder,
                        ink = ink,
                        sub = sub,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { trigger(CommuteTarget.FOOD) },
                    )
                }
            }

            when {
                navActive -> NavActivePill(dark = dark, onOpenMap = onOpenMap)
                blocked -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFF9F0A).copy(alpha = if (dark) 0.18f else 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "行车限制期间暂不可发起导航",
                            color = if (dark) Color(0xFFFFD080) else Color(0xFF9A5B00),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "上下滑或点右上角切换卡片",
                            color = sub.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ClockDateCard(
    modifier: Modifier,
    music: NowPlaying,
    navActive: Boolean,
    onOpenMusic: () -> Unit,
    onOpenMap: () -> Unit,
) {
    val dark = CarDark
    val ink = if (dark) Color(0xFFF7F7FC) else Color(0xFF1C1C1E)
    val sub = if (dark) Color(0xFFAEAEB2) else Color(0xFF636366)
    val cardBg = if (dark) {
        Brush.linearGradient(listOf(Color(0xF0151822), Color(0xF01E2230)))
    } else {
        Brush.linearGradient(listOf(Color(0xF5FFFFFF), Color(0xF2EEF2F8)))
    }

    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            now = LocalDateTime.now()
        }
    }

    val hour = now.hour
    val isDaytime = hour in 6..18
    val periodLabel = when (hour) {
        in 5..8 -> "清晨"
        in 9..11 -> "上午"
        in 12..13 -> "中午"
        in 14..17 -> "下午"
        in 18..22 -> "晚上"
        else -> "深夜"
    }
    val weekdayLabel = when (now.dayOfWeek) {
        DayOfWeek.MONDAY -> "星期一"
        DayOfWeek.TUESDAY -> "星期二"
        DayOfWeek.WEDNESDAY -> "星期三"
        DayOfWeek.THURSDAY -> "星期四"
        DayOfWeek.FRIDAY -> "星期五"
        DayOfWeek.SATURDAY -> "星期六"
        DayOfWeek.SUNDAY -> "星期日"
    }
    val timeText = remember(now.hour, now.minute) { now.format(ClockHourMinFormat) }
    val secText = now.format(ClockSecFormat)
    val dateText = remember(now.toLocalDate()) { now.format(ClockFullDateFormat) }

    Box(
        modifier
            .graphicsLayer {
                shadowElevation = 8f
                shape = CommuteCardShape
                clip = true
            }
            .background(cardBg, CommuteCardShape)
            .border(
                1.dp,
                if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f),
                CommuteCardShape,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top period pill (leaves right room for 3-tab switcher pill).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 108.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (isDaytime) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay,
                    contentDescription = null,
                    tint = if (isDaytime) Color(0xFFFF9F0A) else Color(0xFF64D2FF),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = periodLabel,
                    color = sub,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            // Center giant clock & date.
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = timeText,
                        color = ink,
                        fontSize = 58.sp,
                        lineHeight = 60.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Box(
                        modifier = Modifier
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CarAccent.copy(alpha = if (dark) 0.24f else 0.14f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = secText,
                            color = CarAccent,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                Text(
                    text = "$dateText · $weekdayLabel",
                    color = sub,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Bottom contextual bar.
            when {
                navActive -> NavActivePill(dark = dark, onOpenMap = onOpenMap)
                music.playing && music.title.isNotBlank() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
                            )
                            .clickable(onClick = onOpenMusic)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = CarAccent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        val line = listOfNotNull(
                            music.title.takeIf { it.isNotBlank() },
                            music.artist.takeIf { it.isNotBlank() },
                        ).joinToString(" - ")
                        Text(
                            text = line,
                            color = ink.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "上下滑或点右上角切换卡片",
                            color = sub.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavActivePill(dark: Boolean, onOpenMap: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF30D158).copy(alpha = if (dark) 0.22f else 0.14f))
            .clickable(onClick = onOpenMap)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Navigation,
            contentDescription = null,
            tint = Color(0xFF30D158),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "导航进行中 · 点此返回全屏地图",
            color = if (dark) Color(0xFF8EF5A8) else Color(0xFF1A7F37),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CommutePrimaryButton(
    target: CommuteTarget,
    subtitle: String,
    recommended: Boolean,
    opening: Boolean,
    enabled: Boolean,
    dark: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val icon = if (target == CommuteTarget.HOME) Icons.Rounded.Home else Icons.Rounded.Business
    val bgModifier = if (recommended) {
        Modifier.background(
            Brush.linearGradient(
                if (dark) listOf(Color(0xFF0A84FF), Color(0xFF2563EB))
                else listOf(Color(0xFF007AFF), Color(0xFF2563EB)),
            ),
            shape,
        )
    } else {
        Modifier
            .background(
                if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.055f),
                shape,
            )
            .border(
                1.dp,
                if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.07f),
                shape,
            )
    }
    val fg = when {
        recommended -> Color.White
        dark -> Color(0xFFF7F7FC)
        else -> Color(0xFF1C1C1E)
    }
    val subFg = fg.copy(alpha = 0.80f)

    Box(
        modifier = modifier
            .clip(shape)
            .then(bgModifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (recommended) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "推荐",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        Column(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = target.labelZh,
                tint = if (enabled) fg else fg.copy(alpha = 0.45f),
                modifier = Modifier.size(26.dp),
            )
            Text(
                text = if (opening) "正在打开..." else target.labelZh,
                color = if (enabled) fg else fg.copy(alpha = 0.45f),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = if (enabled) subFg else subFg.copy(alpha = 0.4f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CommutePoiTile(
    target: CommuteTarget,
    icon: ImageVector,
    tint: Color,
    opening: Boolean,
    enabled: Boolean,
    bg: Color,
    border: Color,
    ink: Color,
    sub: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = target.labelZh,
                tint = if (enabled) tint else tint.copy(alpha = 0.45f),
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = if (opening) "正在打开..." else target.labelZh,
            color = if (enabled) ink else sub.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
