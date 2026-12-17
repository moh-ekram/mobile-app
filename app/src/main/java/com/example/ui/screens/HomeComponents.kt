package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.cache.HomeGroupStat
import com.example.data.firebase.PackageAccessResolver
import com.example.data.firebase.PackageBundleBreakdown
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemotePackageAdItem
import com.example.ui.theme.*

@Composable
internal fun StatCircle(
    title: String,
    count: Int,
    percentage: Int,
    progress: Float,
    strokeColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 4.dp, horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(52.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidthPx = 3.dp.toPx()
                val radius = (size.minDimension - strokeWidthPx) / 2f
                val centerOffset = center

                val innerRadius = radius - (strokeWidthPx / 2f) + 0.5f
                drawCircle(
                    color = palette.surface,
                    radius = maxOf(0f, innerRadius),
                    center = centerOffset
                )

                drawCircle(
                    color = strokeColor.copy(alpha = 0.15f),
                    radius = radius,
                    center = centerOffset,
                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                )

                if (progress > 0f) {
                    val sweepAngle = (progress.coerceIn(0f, 1f)) * 360f
                    drawArc(
                        color = strokeColor,
                        startAngle = -90f,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = count.toString(),
                    fontFamily = PoppinsFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Text(
                    text = "$percentage%",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = strokeColor.copy(alpha = 0.85f)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun QuickPracticeFlatItem(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val bgAlpha = if (palette.isDark) 0.22f else 0.12f
    val borderAlpha = if (palette.isDark) 0.30f else 0.18f

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(accentColor.copy(alpha = bgAlpha))
                .border(0.75.dp, accentColor.copy(alpha = borderAlpha), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun CourseGroupBarDiagramCard(
    groups: List<HomeGroupStat>,
    onSelectGroup: (String) -> Unit
) {
    val palette = LocalAppPalette.current

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BarChart,
                            contentDescription = "Course Group Statistics",
                            tint = IndigoPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Course Groups (${groups.size})",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        if (groups.isNotEmpty()) {
                            val avgPercent = (groups.sumOf { it.percentage }.toFloat() / groups.size).toInt()
                            Text(
                                text = "Know % height • Top tag soft gradient • Avg $avgPercent%",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = palette.border, thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(10.dp))

            if (groups.isNotEmpty()) {
                ScrollableGroupBarChart(
                    groups = groups,
                    onSelectGroup = onSelectGroup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_groups_circles_container")
                )
                Spacer(modifier = Modifier.height(8.dp))
                GroupTagLegendRow(palette = palette)
            } else {
                Text(
                    text = "No groups available for this course.",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
private fun GroupTagLegendRow(palette: AppPalette) {
    val items = listOf(
        "Know" to EmeraldSuccess,
        "Almost" to TealAlmost,
        "Confusion" to AmberWarning,
        "Don't Know" to RoseError,
        "Unrated" to IndigoSecondary.copy(alpha = if (palette.isDark) 0.85f else 0.72f)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (label, dotColor) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = label,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
private fun ScrollableGroupBarChart(
    groups: List<HomeGroupStat>,
    onSelectGroup: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val plotHeight = 148.dp
    val xAxisHeight = 24.dp
    val yAxisWidth = 34.dp
    val barColumnWidth = 48.dp
    val yTicks = listOf(100, 80, 60, 40, 20, 0)
    val gridColor = palette.border.copy(alpha = if (palette.isDark) 0.45f else 0.7f)

    Row(
        modifier = modifier.height(plotHeight + xAxisHeight),
        verticalAlignment = Alignment.Top
    ) {
        // Fixed Y-Axis Percentage Scale
        Column(
            modifier = Modifier
                .width(yAxisWidth)
                .height(plotHeight),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End
        ) {
            yTicks.forEach { tick ->
                Text(
                    text = "$tick%",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
        }

        // Horizontally Scrollable Fixed-Row Bar Plot
        Box(
            modifier = Modifier
                .weight(1f)
                .height(plotHeight + xAxisHeight)
        ) {
            // Subtle Y-axis tick gridlines spanning visible plot area
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(plotHeight)
            ) {
                val steps = 5
                for (i in 0..steps) {
                    val y = (size.height / steps) * i
                    drawLine(
                        color = if (i == steps) palette.border else gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = if (i == steps) 1.2.dp.toPx() else 0.6.dp.toPx()
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.Bottom
            ) {
                groups.forEach { grp ->
                    val animatedProgress by animateFloatAsState(
                        targetValue = grp.progress.coerceIn(0f, 1f),
                        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
                        label = "bar_${grp.group}"
                    )
                    val dominantTag = remember(grp) { grp.dominantTag() }
                    val dominantColor = remember(dominantTag, palette.isDark) {
                        when (dominantTag) {
                            "know" -> EmeraldSuccess
                            "almost_learned" -> TealAlmost
                            "confusion" -> AmberWarning
                            "dont_know" -> RoseError
                            else -> if (palette.isDark) Color(0xFF818CF8) else IndigoSecondary
                        }
                    }
                    val softBarBrush = remember(dominantColor, grp.percentage, palette.isDark) {
                        if (grp.percentage > 0) {
                            Brush.verticalGradient(
                                colors = listOf(
                                    dominantColor.copy(alpha = if (palette.isDark) 0.72f else 0.66f),
                                    dominantColor.copy(alpha = if (palette.isDark) 0.34f else 0.28f),
                                    dominantColor.copy(alpha = if (palette.isDark) 0.08f else 0.04f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(
                                    dominantColor.copy(alpha = if (palette.isDark) 0.50f else 0.45f),
                                    dominantColor.copy(alpha = if (palette.isDark) 0.16f else 0.12f)
                                )
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .width(barColumnWidth)
                            .height(plotHeight + xAxisHeight)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectGroup(grp.group) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Bar plot column (Height = Know %, Single soft gradient color = Dominant tag)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(plotHeight)
                                .padding(horizontal = 3.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            val maxBarAreaHeight = plotHeight - 18.dp
                            val fillHeight = (maxBarAreaHeight * animatedProgress).coerceAtLeast(
                                if (grp.percentage > 0) 6.dp else 4.dp
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Text(
                                    text = "${grp.percentage}%",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 8.5.sp,
                                    fontWeight = if (grp.percentage > 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (grp.percentage > 0) dominantColor else palette.textMuted,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(fillHeight)
                                        .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                        .background(softBarBrush)
                                )
                            }
                        }

                        // X-Axis Label
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(xAxisHeight),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = grp.shortLabel,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PackagesCarouselSection(
    packages: List<RemotePackageAdItem>,
    entitlements: PackageEntitlements = PackageEntitlements(),
    packageBreakdowns: Map<String, PackageBundleBreakdown> = emptyMap(),
    activatingPackageIds: Set<String> = emptySet(),
    onActivateFreePackage: (RemotePackageAdItem) -> Unit = {},
    onOpenPaidPackageCheckout: (RemotePackageAdItem) -> Unit = {},
    onNavigate: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    var selectedPackage by remember { mutableStateOf<RemotePackageAdItem?>(null) }

    selectedPackage?.let { pkg ->
        val isEnrolled = entitlements.isPackageEnrolled(pkg.id)
        val isActivating = pkg.id in activatingPackageIds
        val breakdown = packageBreakdowns[pkg.id] ?: PackageBundleBreakdown()
        PackageDetailDialog(
            pkg = pkg,
            isEnrolled = isEnrolled,
            isActivating = isActivating,
            breakdown = breakdown,
            onDismiss = { selectedPackage = null },
            onNavigateRoute = { route ->
                selectedPackage = null
                onNavigate(route)
            },
            onActionClick = {
                selectedPackage = null
                handlePackageAdAction(
                    context = context,
                    pkg = pkg,
                    isEnrolled = isEnrolled,
                    onNavigate = onNavigate,
                    onActivateFreePackage = onActivateFreePackage,
                    onOpenPaidPackageCheckout = onOpenPaidPackageCheckout
                )
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Packages",
                fontFamily = PoppinsFontFamily,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            if (packages.isNotEmpty()) {
                Text(
                    text = "${packages.size} ${if (packages.size == 1) "offer" else "offers"}",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
            }
        }

        if (packages.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_packages_empty_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.10f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.LocalOffer,
                            contentDescription = "Packages",
                            tint = IndigoPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "No active packages yet",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Course & study bundle banners published from the Admin website will appear here.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        } else {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_packages_carousel"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(packages, key = { it.id }) { pkg ->
                    val isEnrolled = entitlements.isPackageEnrolled(pkg.id)
                    val isActivating = pkg.id in activatingPackageIds
                    val breakdown = packageBreakdowns[pkg.id] ?: PackageBundleBreakdown()
                    PackageBannerCard(
                        pkg = pkg,
                        isEnrolled = isEnrolled,
                        isActivating = isActivating,
                        breakdown = breakdown,
                        onClick = { selectedPackage = pkg },
                        onQuickActionClick = {
                            if (!isActivating) {
                                handlePackageAdAction(
                                    context = context,
                                    pkg = pkg,
                                    isEnrolled = isEnrolled,
                                    onNavigate = onNavigate,
                                    onActivateFreePackage = onActivateFreePackage,
                                    onOpenPaidPackageCheckout = onOpenPaidPackageCheckout
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PackageBannerCard(
    pkg: RemotePackageAdItem,
    isEnrolled: Boolean = false,
    isActivating: Boolean = false,
    breakdown: PackageBundleBreakdown = PackageBundleBreakdown(),
    onClick: () -> Unit,
    onQuickActionClick: () -> Unit = onClick
) {
    val palette = LocalAppPalette.current
    val baseColor = remember(pkg.accentColorHex, pkg.id) {
        parseHexColorOrDefault(pkg.accentColorHex, defaultPackageAccentColor(pkg.id))
    }
    val bundleCounts = remember(breakdown) { breakdown.summaryPills() }
    val effectiveActivating = isActivating && !isEnrolled
    val ctaText = remember(pkg, isEnrolled, effectiveActivating) {
        resolvePackageCtaText(pkg = pkg, isEnrolled = isEnrolled, isActivating = effectiveActivating, compact = true)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.surface,
        shadowElevation = if (palette.isDark) 0.dp else 1.dp,
        modifier = Modifier
            .width(288.dp)
            .height(172.dp)
            .testTag("package_ad_card_${pkg.id}")
    ) {
        if (pkg.usesCustomImage) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(baseColor.copy(alpha = 0.12f))
            ) {
                AsyncImage(
                    model = pkg.imageUrl,
                    contentDescription = pkg.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (isEnrolled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(EmeraldSuccess)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Enrolled",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (bundleCounts.isNotEmpty()) bundleCounts.joinToString(" • ") else pkg.title,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    PackageBannerCtaPill(
                        label = ctaText,
                        tint = if (isEnrolled) EmeraldSuccess else baseColor,
                        isActivating = effectiveActivating,
                        onClick = onQuickActionClick,
                        testTag = "package_cta_${pkg.id}"
                    )
                }
            }
        } else {
            val endColor = Color(
                red = (baseColor.red * 0.72f).coerceIn(0f, 1f),
                green = (baseColor.green * 0.72f).coerceIn(0f, 1f),
                blue = (baseColor.blue * 0.88f).coerceIn(0f, 1f),
                alpha = 1f
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(baseColor, endColor)
                        )
                    )
            ) {
                // Subtle decorative circles matching modern iOS/editorial banners
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.08f),
                        radius = size.height * 0.58f,
                        center = Offset(size.width * 0.92f, size.height * 0.15f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.06f),
                        radius = size.height * 0.36f,
                        center = Offset(size.width * 0.78f, size.height * 0.92f)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Row: Badge + Enrolled/Price
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isEnrolled) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(EmeraldSuccess)
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "ENROLLED",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        } else if (pkg.badgeText.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = pkg.badgeText.uppercase(),
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        if (!isEnrolled && pkg.priceText.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.22f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                if (pkg.originalPriceText.isNotBlank()) {
                                    Text(
                                        text = pkg.originalPriceText,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 10.sp,
                                        color = Color.White.copy(alpha = 0.72f),
                                        textDecoration = TextDecoration.LineThrough,
                                        maxLines = 1
                                    )
                                }
                                Text(
                                    text = pkg.priceText,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Middle: Title + Subtitle + Bundle Counts
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = pkg.title,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 19.sp
                        )
                        if (pkg.subtitle.isNotBlank()) {
                            Text(
                                text = pkg.subtitle,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.86f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (bundleCounts.isNotEmpty()) {
                            Text(
                                text = bundleCounts.joinToString(" • "),
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.94f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Bottom Row: Features Chips + CTA
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val chipLabels = if (pkg.features.isNotEmpty()) pkg.features else bundleCounts
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            chipLabels.take(3).forEach { feat ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.18f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = feat,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (chipLabels.size > 3) {
                                Text(
                                    text = "+${chipLabels.size - 3}",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        PackageBannerCtaPill(
                            label = ctaText,
                            tint = if (isEnrolled) EmeraldSuccess else baseColor,
                            isActivating = effectiveActivating,
                            onClick = onQuickActionClick,
                            testTag = "package_cta_${pkg.id}"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PackageBannerCtaPill(
    label: String,
    tint: Color,
    isActivating: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White)
            .clickable(enabled = !isActivating) { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            fontFamily = PoppinsFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1
        )
        if (isActivating) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.6.dp,
                color = tint
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(11.dp)
            )
        }
    }
}

@Composable
private fun PackageDetailDialog(
    pkg: RemotePackageAdItem,
    isEnrolled: Boolean = false,
    isActivating: Boolean = false,
    breakdown: PackageBundleBreakdown = PackageBundleBreakdown(),
    onDismiss: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onActionClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val baseColor = remember(pkg.accentColorHex, pkg.id) {
        parseHexColorOrDefault(pkg.accentColorHex, defaultPackageAccentColor(pkg.id))
    }
    val bundleCounts = remember(breakdown) { breakdown.summaryPills() }
    val hasInAppDestinations = pkg.courseIds.isNotEmpty() ||
        pkg.qbIds.isNotEmpty() ||
        pkg.examCourseIds.isNotEmpty() ||
        pkg.examIds.isNotEmpty() ||
        resolvePackageTargetRoute(pkg.targetRoute) != null
    val hasAction = isEnrolled || pkg.isFreePackage || pkg.actionUrl.isNotBlank() || hasInAppDestinations

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pkg.title,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = palette.textMuted
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pkg.usesCustomImage) {
                    AsyncImage(
                        model = pkg.imageUrl,
                        contentDescription = pkg.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }

                if (pkg.subtitle.isNotBlank()) {
                    Text(
                        text = pkg.subtitle,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = baseColor
                    )
                }

                if (pkg.priceText.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = pkg.priceText,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        if (pkg.originalPriceText.isNotBlank()) {
                            Text(
                                text = pkg.originalPriceText,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.sp,
                                color = palette.textMuted,
                                textDecoration = TextDecoration.LineThrough
                            )
                        }
                        if (pkg.badgeText.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(baseColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = pkg.badgeText,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = baseColor
                                )
                            }
                        }
                    }
                }

                if (bundleCounts.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        bundleCounts.forEach { countLabel ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(baseColor.copy(alpha = if (palette.isDark) 0.22f else 0.11f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = countLabel,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = baseColor
                                )
                            }
                        }
                    }
                }

                if (pkg.description.isNotBlank()) {
                    Text(
                        text = pkg.description,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                        lineHeight = 18.sp
                    )
                }

                if (isEnrolled) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldSuccess.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldSuccess,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Enrolled • Included modules are unlocked in your account.",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldSuccess
                            )
                        }
                    }
                    if (pkg.courseIds.isNotEmpty() || pkg.qbIds.isNotEmpty() || pkg.examCourseIds.isNotEmpty() || pkg.examIds.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (pkg.courseIds.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onNavigateRoute("courses") },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("Courses", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (pkg.qbIds.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onNavigateRoute("question_bank") },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("Q. Bank", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (pkg.examCourseIds.isNotEmpty() || pkg.examIds.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { onNavigateRoute("exam") },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text("Exams", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                if (breakdown.courseNames.isNotEmpty()) {
                    PackageBreakdownSection(
                        title = "Courses (${breakdown.courseCount})",
                        icon = Icons.Outlined.School,
                        tint = IndigoPrimary,
                        names = breakdown.courseNames,
                        palette = palette
                    )
                }

                if (breakdown.qbNames.isNotEmpty()) {
                    PackageBreakdownSection(
                        title = "Question Banks (${breakdown.qbCount})",
                        icon = Icons.Outlined.Quiz,
                        tint = Color(0xFF0284C7),
                        names = breakdown.qbNames,
                        palette = palette
                    )
                }

                if (breakdown.examCourseNames.isNotEmpty()) {
                    val examHeader = if (breakdown.totalExamCount > 0) {
                        "Exam Courses (${breakdown.examCourseCount} • ${breakdown.totalExamCount} Exams)"
                    } else {
                        "Exam Courses (${breakdown.examCourseCount})"
                    }
                    PackageBreakdownSection(
                        title = examHeader,
                        icon = Icons.Outlined.Assignment,
                        tint = EmeraldSuccess,
                        names = breakdown.examCourseNames,
                        palette = palette
                    )
                }

                if (pkg.features.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Included Features",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        pkg.features.forEach { feat ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = feat,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.5.sp,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (hasAction) {
                val effectiveActivating = isActivating && !isEnrolled
                val buttonText = resolvePackageCtaText(
                    pkg = pkg,
                    isEnrolled = isEnrolled,
                    isActivating = effectiveActivating,
                    compact = false
                )
                Button(
                    onClick = onActionClick,
                    enabled = !effectiveActivating,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isEnrolled) EmeraldSuccess else baseColor
                    )
                ) {
                    if (effectiveActivating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = buttonText,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Close",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IndigoPrimary
                    )
                }
            }
        }
    )
}

@Composable
private fun PackageBreakdownSection(
    title: String,
    icon: ImageVector,
    tint: Color,
    names: List<String>,
    palette: AppPalette
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.background,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = title,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
            }
            names.forEach { name ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(tint)
                    )
                    Text(
                        text = name,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

internal fun resolvePackageTargetRoute(rawRoute: String): String? {
    val clean = rawRoute.trim().lowercase()
    return when (clean) {
        "courses", "course", "course_library" -> "courses"
        "exam", "exams" -> "exam"
        "question_bank", "qb", "questionbank" -> "question_bank"
        "books", "book", "ebook", "ebooks" -> "books"
        "article_reader", "articles", "article" -> "article_reader"
        "confusion_set", "confusion" -> "confusion_set"
        "course_quiz", "quiz" -> "course_quiz"
        "flashcard", "flashcards" -> "flashcard"
        else -> null
    }
}

internal fun openExternalPackageCheckoutUrl(
    context: android.content.Context,
    rawUrl: String
) {
    val url = rawUrl.trim()
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
        return
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Chrome Custom Tabs lightweight hint (falls back cleanly to default browser)
            val customTabExtras = Bundle().apply {
                putBinder("android.support.customtabs.extra.SESSION", null)
                putInt("android.support.customtabs.extra.TOOLBAR_COLOR", IndigoPrimary.toArgb())
            }
            putExtras(customTabExtras)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

private fun resolvePackageCtaText(
    pkg: RemotePackageAdItem,
    isEnrolled: Boolean,
    isActivating: Boolean,
    compact: Boolean
): String {
    if (isEnrolled) return if (compact) "Open" else "Enrolled / Open"
    if (isActivating) return "Activating..."
    val rawCta = pkg.ctaLabel.trim()
    val isGenericCta = rawCta.isBlank() ||
        rawCta.equals("View Details", ignoreCase = true) ||
        rawCta.equals("Explore", ignoreCase = true)
    return when {
        pkg.isFreePackage -> {
            if (isGenericCta || rawCta.equals("Enroll Now", ignoreCase = true)) {
                "Free Access"
            } else {
                rawCta
            }
        }
        !isGenericCta -> rawCta
        pkg.actionUrl.isNotBlank() -> "Enroll Now"
        else -> if (compact) "Explore" else "Open"
    }
}

private fun handlePackageAdAction(
    context: android.content.Context,
    pkg: RemotePackageAdItem,
    isEnrolled: Boolean = false,
    onNavigate: (String) -> Unit,
    onActivateFreePackage: (RemotePackageAdItem) -> Unit = {},
    onOpenPaidPackageCheckout: (RemotePackageAdItem) -> Unit = {}
) {
    if (isEnrolled) {
        val inAppRoute = resolvePackageTargetRoute(pkg.targetRoute)
            ?: PackageAccessResolver.resolvePrimaryInAppRouteForPackage(pkg)
        if (inAppRoute != null) {
            onNavigate(inAppRoute)
            return
        }
    }

    if (pkg.isFreePackage) {
        onActivateFreePackage(pkg)
        return
    }

    val url = pkg.actionUrl.trim()
    if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
        onOpenPaidPackageCheckout(pkg)
        openExternalPackageCheckoutUrl(context, url)
        return
    }

    val fallbackRoute = resolvePackageTargetRoute(pkg.targetRoute)
        ?: PackageAccessResolver.resolvePrimaryInAppRouteForPackage(pkg)
    if (fallbackRoute != null) {
        onNavigate(fallbackRoute)
    }
}

private fun parseHexColorOrDefault(raw: String, fallback: Color): Color {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6 && cleaned.length != 8) return fallback
    return try {
        val parsed = cleaned.toLong(16)
        if (cleaned.length == 6) Color(0xFF000000L or parsed) else Color(parsed)
    } catch (_: Exception) {
        fallback
    }
}

private fun defaultPackageAccentColor(id: String): Color {
    val palette = listOf(
        IndigoPrimary,
        Color(0xFF0284C7),
        EmeraldSuccess,
        Color(0xFF7C3AED),
        Color(0xFFD97706)
    )
    val idx = (id.hashCode() and 0x7FFFFFFF) % palette.size
    return palette[idx]
}
