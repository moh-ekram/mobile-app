package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.firebase.PackageAccessResolver
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemoteCatalogItem
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.*
import com.example.ui.components.MinimalGridTile
import com.example.ui.components.MinimalOptionGrid
import com.example.ui.components.MinimalStatusIconRow
import com.example.ui.components.buildStandardStatusOptions
import com.example.ui.theme.*
import com.example.ui.util.HapticHelper
import com.example.ui.util.TtsManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun QuestionBankDashboardView(
    questions: List<QuestionBankEntity>,
    catalogQBFiles: List<RemoteCatalogItem> = emptyList(),
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    isRefreshingCatalog: Boolean = false,
    catalogLoadError: String? = null,
    isUserSignedIn: Boolean = false,
    downloadingCourseFileIds: Set<String> = emptySet(),
    onRefreshCatalog: () -> Unit = {},
    onOpenLogin: () -> Unit = {},
    onDownloadCatalogQB: (RemoteCatalogItem) -> Unit = {},
    onStartQuiz: (bankName: String, status: String, f1: Set<String>, f2: Set<String>, f3: Set<String>, count: Int, order: String, viewMode: String) -> Unit,
    onDeleteQuestionsByBank: (bankName: String, keepProgress: Boolean) -> Unit,
    onBackupQBProgress: () -> Unit = {},
    onRestoreQBProgress: (bytes: ByteArray) -> Unit = {}
) {
    val context = LocalContext.current
    val qbProgressFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null && bytes.isNotEmpty()) {
                    onRestoreQBProgress(bytes)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    var configuringBank by remember { mutableStateOf<String?>(null) }
    var selectedBankDetail by remember { mutableStateOf<String?>(null) }
    var expandedBanks by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deletingBank by remember { mutableStateOf<String?>(null) }
    var showImportCatalogModal by remember { mutableStateOf(false) }

    val banksMap = remember(questions) {
        if (questions.isEmpty()) {
            emptyMap()
        } else {
            questions.groupBy { it.bankName.ifBlank { "General QB" } }
        }
    }

    LaunchedEffect(banksMap) {
        val current = selectedBankDetail
        if (current != null && !banksMap.containsKey(current)) {
            selectedBankDetail = null
        }
    }

    val activeDetailName = selectedBankDetail
    val activeDetailQuestions = if (activeDetailName != null) banksMap[activeDetailName] else null

    if (activeDetailName != null && activeDetailQuestions != null) {
        QuestionBankDetailView(
            bankName = activeDetailName,
            bankQuestions = activeDetailQuestions,
            onBack = { selectedBankDetail = null },
            onDeleteClick = {
                deletingBank = activeDetailName
            },
            onStartQuiz = onStartQuiz
        )
    } else {
    val palette = LocalAppPalette.current
    val qbPrefs = remember(context) { context.getSharedPreferences("qb_typography_settings", Context.MODE_PRIVATE) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("qb_dashboard_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // Top Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Question Bank",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                IconButton(
                    onClick = { showImportCatalogModal = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("qb_import_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = "Import",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Empty state if no banks
        if (banksMap.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(IndigoPrimary.copy(alpha = 0.11f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Quiz,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "No Question Banks",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Browse active Question Banks published by Admin to download for offline practice.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.5.sp,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { showImportCatalogModal = true },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier
                                .height(42.dp)
                                .clip(CircleShape)
                                .background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Browse Catalog", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }
        } else {
            // Render each bank as a clean white 16.dp iOS card with collapsible stats/actions
            items(banksMap.entries.toList(), key = { it.key }) { (bankName, bankQuestions) ->
                val totalCount = bankQuestions.size
                val knowCount = bankQuestions.count { it.status.equals("know", true) }
                val confusionCount = bankQuestions.count { it.status.equals("confusion", true) || it.status.equals("review", true) }
                val dontKnowCount = bankQuestions.count { it.status.equals("dont_know", true) }
                val unratedCount = bankQuestions.count { it.status.isBlank() || it.status.equals("unrated", true) }

                val knowPercent = if (totalCount > 0) (knowCount * 100 / totalCount) else 0
                val confusionPercent = if (totalCount > 0) (confusionCount * 100 / totalCount) else 0
                val dontKnowPercent = if (totalCount > 0) (dontKnowCount * 100 / totalCount) else 0
                val unratedPercent = if (totalCount > 0) (unratedCount * 100 / totalCount) else 0

                val knowProgress = if (totalCount > 0) knowCount.toFloat() / totalCount.toFloat() else 0f
                val confusionProgress = if (totalCount > 0) confusionCount.toFloat() / totalCount.toFloat() else 0f
                val dontKnowProgress = if (totalCount > 0) dontKnowCount.toFloat() / totalCount.toFloat() else 0f
                val unratedProgress = if (totalCount > 0) unratedCount.toFloat() / totalCount.toFloat() else 0f

                val isExpanded = bankName in expandedBanks
                val tagSlug = bankName.lowercase().replace(" ", "_")

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surface,
                    shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qb_card_$tagSlug")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedBankDetail = bankName }
                                .testTag("qb_name_$tagSlug"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bankName,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 2.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$knowPercent% · $totalCount",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.textMuted
                            )
                            IconButton(
                                onClick = {
                                    expandedBanks = if (isExpanded) expandedBanks - bankName else expandedBanks + bankName
                                },
                                modifier = Modifier
                                    .size(34.dp)
                                    .testTag("qb_expand_$tagSlug")
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = if (isExpanded) "Collapse actions" else "Expand actions",
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Always show smaller percentage rings so each card maintains a ~10:3 aspect ratio
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QBStatCircle(
                                title = "Know",
                                count = knowCount,
                                percentage = knowPercent,
                                progress = knowProgress,
                                strokeColor = EmeraldSuccess,
                                textColor = EmeraldSuccess,
                                circleSize = 36.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onStartQuiz(bankName, "know", emptySet(), emptySet(), emptySet(), 0, "serial", "continuous")
                                }
                            )
                            QBStatCircle(
                                title = "Review",
                                count = confusionCount,
                                percentage = confusionPercent,
                                progress = confusionProgress,
                                strokeColor = AmberWarning,
                                textColor = AmberWarning,
                                circleSize = 36.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onStartQuiz(bankName, "confusion", emptySet(), emptySet(), emptySet(), 0, "serial", "continuous")
                                }
                            )
                            QBStatCircle(
                                title = "Don't Know",
                                count = dontKnowCount,
                                percentage = dontKnowPercent,
                                progress = dontKnowProgress,
                                strokeColor = RoseError,
                                textColor = RoseError,
                                circleSize = 36.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onStartQuiz(bankName, "dont_know", emptySet(), emptySet(), emptySet(), 0, "serial", "continuous")
                                }
                            )
                            QBStatCircle(
                                title = "Unrated",
                                count = unratedCount,
                                percentage = unratedPercent,
                                progress = unratedProgress,
                                strokeColor = IndigoPrimary,
                                textColor = palette.textPrimary,
                                circleSize = 36.dp,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onStartQuiz(bankName, "unrated", emptySet(), emptySet(), emptySet(), 0, "serial", "continuous")
                                }
                            )
                        }

                        AnimatedVisibility(
                            visible = isExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(thickness = 0.5.dp, color = palette.border)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { configuringBank = bankName },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = IndigoPrimary.copy(alpha = 0.10f),
                                            contentColor = IndigoPrimary
                                        ),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Tune,
                                            contentDescription = "Filters",
                                            tint = IndigoPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Filters",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = IndigoPrimary
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            val savedStatus = qbPrefs.getString("qb_status_$bankName", "all") ?: "all"
                                            val savedOrder = qbPrefs.getString("qb_question_order", "serial") ?: "serial"
                                            val savedView = qbPrefs.getString("qb_view_mode", "continuous") ?: "continuous"
                                            val savedCount = qbPrefs.getInt("qb_count_$bankName", 0)
                                            val savedF1 = qbPrefs.getStringSet("qb_f1_$bankName", emptySet()) ?: emptySet()
                                            val savedF2 = qbPrefs.getStringSet("qb_f2_$bankName", emptySet()) ?: emptySet()
                                            val savedF3 = qbPrefs.getStringSet("qb_f3_$bankName", emptySet()) ?: emptySet()
                                            onStartQuiz(bankName, savedStatus, savedF1, savedF2, savedF3, savedCount, savedOrder, savedView)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = "Practice",
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                fontFamily = PoppinsFontFamily
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
    }

    if (showImportCatalogModal) {
        QuestionBankCatalogModal(
            catalogQBFiles = catalogQBFiles,
            banksMap = banksMap,
            packageAds = packageAds,
            packageEntitlements = packageEntitlements,
            downloadingCourseFileIds = downloadingCourseFileIds,
            isRefreshingCatalog = isRefreshingCatalog,
            catalogLoadError = catalogLoadError,
            isUserSignedIn = isUserSignedIn,
            onRefreshCatalog = onRefreshCatalog,
            onOpenLogin = {
                showImportCatalogModal = false
                onOpenLogin()
            },
            onDownloadCatalogQB = onDownloadCatalogQB,
            onDismiss = { showImportCatalogModal = false }
        )
    }

    // Delete Confirmation Dialog (Keep Progress vs Delete All)
    if (deletingBank != null) {
        val target = deletingBank!!
        AlertDialog(
            onDismissRequest = { deletingBank = null },
            title = {
                Text(
                    text = "Remove Question Bank",
                    fontFamily = PoppinsFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = SlateText
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Remove \"$target\" from offline storage?",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateText
                    )
                    Text(
                        text = "• Keep Progress: Removes downloaded questions, but keeps your answer history for re-download or backup restore.\n• Delete All: Removes the bank, questions, and saved progress records.",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        color = SlateMuted
                    )
                }
            },
            confirmButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            onDeleteQuestionsByBank(target, true)
                            if (selectedBankDetail == target) {
                                selectedBankDetail = null
                            }
                            deletingBank = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qb_delete_keep_progress_btn")
                    ) {
                        Text("Keep Progress", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                    Button(
                        onClick = {
                            onDeleteQuestionsByBank(target, false)
                            if (selectedBankDetail == target) {
                                selectedBankDetail = null
                            }
                            deletingBank = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qb_delete_all_btn")
                    ) {
                        Text("Delete All", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deletingBank = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("qb_delete_cancel_btn")
                ) {
                    Text("Cancel", color = SlateMuted, fontSize = 12.sp)
                }
            },
            shape = RoundedCornerShape(18.dp),
            containerColor = Color.White
        )
    }

    // Configure & Filter Modal Dialog for specific bank
    if (configuringBank != null) {
        val target = configuringBank!!
        val bankQuestions = remember(questions, target) {
            questions.filter { it.bankName.equals(target, ignoreCase = true) }
        }
        val qbPrefs = remember(context) { context.getSharedPreferences("qb_typography_settings", Context.MODE_PRIVATE) }
        var questionOrder by remember(target) { mutableStateOf(qbPrefs.getString("qb_question_order", "serial") ?: "serial") }
        var quizViewMode by remember(target) { mutableStateOf(qbPrefs.getString("qb_view_mode", "continuous") ?: "continuous") }
        var selectedStatus by remember(target) { mutableStateOf(qbPrefs.getString("qb_status_$target", qbPrefs.getString("qb_selected_status", "all") ?: "all") ?: "all") }
        var selectedF1 by remember(target) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f1_$target", emptySet()) ?: emptySet()) }
        var selectedF2 by remember(target) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f2_$target", emptySet()) ?: emptySet()) }
        var selectedF3 by remember(target) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f3_$target", emptySet()) ?: emptySet()) }
        var questionCount by remember(target, bankQuestions) { mutableIntStateOf(qbPrefs.getInt("qb_count_$target", qbPrefs.getInt("qb_question_count", 0))) }
        var qSize by remember(target) { mutableFloatStateOf(qbPrefs.getFloat("qb_q_font_size", 16f)) }

        Dialog(onDismissRequest = { configuringBank = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = target,
                            fontFamily = PoppinsFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = SlateText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { configuringBank = null },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    QuestionBankConfigView(
                        questions = bankQuestions,
                        selectedStatus = selectedStatus,
                        onStatusChange = { selectedStatus = it },
                        questionOrder = questionOrder,
                        onOrderChange = { questionOrder = it },
                        quizViewMode = quizViewMode,
                        onViewModeChange = { quizViewMode = it },
                        selectedFilters1 = selectedF1,
                        selectedFilters2 = selectedF2,
                        selectedFilters3 = selectedF3,
                        questionCount = questionCount,
                        fontSize = qSize,
                        onFontSizeChange = { next ->
                            qSize = next
                            qbPrefs.edit().putFloat("qb_q_font_size", next).apply()
                        },
                        onFilter1Toggle = { opt ->
                            selectedF1 = if (opt in selectedF1) selectedF1 - opt else selectedF1 + opt
                        },
                        onFilter1SelectAll = {
                            selectedF1 = bankQuestions.mapNotNull { it.filter1 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        },
                        onFilter1Clear = { selectedF1 = emptySet() },
                        onFilter2Toggle = { opt ->
                            selectedF2 = if (opt in selectedF2) selectedF2 - opt else selectedF2 + opt
                        },
                        onFilter2SelectAll = {
                            selectedF2 = bankQuestions.mapNotNull { it.filter2 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        },
                        onFilter2Clear = { selectedF2 = emptySet() },
                        onFilter3Toggle = { opt ->
                            selectedF3 = if (opt in selectedF3) selectedF3 - opt else selectedF3 + opt
                        },
                        onFilter3SelectAll = {
                            selectedF3 = bankQuestions.mapNotNull { it.filter3 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        },
                        onFilter3Clear = { selectedF3 = emptySet() },
                        onCountChange = { questionCount = it },
                        onDeleteBank = {
                            val toDelete = target
                            configuringBank = null
                            deletingBank = toDelete
                        },
                        onStart = {
                            qbPrefs.edit()
                                .putString("qb_question_order", questionOrder)
                                .putString("qb_view_mode", quizViewMode)
                                .putInt("qb_question_count", questionCount)
                                .putFloat("qb_q_font_size", qSize)
                                .putString("qb_selected_status", selectedStatus)
                                .putString("qb_status_$target", selectedStatus)
                                .putStringSet("qb_f1_$target", selectedF1)
                                .putStringSet("qb_f2_$target", selectedF2)
                                .putStringSet("qb_f3_$target", selectedF3)
                                .putInt("qb_count_$target", questionCount)
                                .apply()
                            onStartQuiz(target, selectedStatus, selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                            configuringBank = null
                        }
                    )
                }
            }
        }
    }
}


@Composable
internal fun QBSegmentedPercentageBar(
    knowProgress: Float,
    reviewProgress: Float,
    dontKnowProgress: Float,
    unratedProgress: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(SlateBorder.copy(alpha = 0.35f))
    ) {
        if (knowProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(knowProgress)
                    .background(EmeraldSuccess)
            )
        }
        if (reviewProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(reviewProgress)
                    .background(AmberWarning)
            )
        }
        if (dontKnowProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(dontKnowProgress)
                    .background(RoseError)
            )
        }
        if (unratedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(unratedProgress)
                    .background(IndigoPrimary.copy(alpha = 0.28f))
            )
        }
    }
}

@Composable
internal fun QuestionBankDetailView(
    bankName: String,
    bankQuestions: List<QuestionBankEntity>,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
    onStartQuiz: (bankName: String, status: String, f1: Set<String>, f2: Set<String>, f3: Set<String>, count: Int, order: String, viewMode: String) -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val qbPrefs = remember(context) { context.getSharedPreferences("qb_typography_settings", Context.MODE_PRIVATE) }

    var questionOrder by remember(bankName) { mutableStateOf(qbPrefs.getString("qb_question_order", "serial") ?: "serial") }
    var quizViewMode by remember(bankName) { mutableStateOf(qbPrefs.getString("qb_view_mode", "continuous") ?: "continuous") }
    var selectedStatus by remember(bankName) { mutableStateOf(qbPrefs.getString("qb_status_$bankName", "all") ?: "all") }
    var selectedF1 by remember(bankName) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f1_$bankName", emptySet()) ?: emptySet()) }
    var selectedF2 by remember(bankName) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f2_$bankName", emptySet()) ?: emptySet()) }
    var selectedF3 by remember(bankName) { mutableStateOf<Set<String>>(qbPrefs.getStringSet("qb_f3_$bankName", emptySet()) ?: emptySet()) }
    var questionCount by remember(bankName) { mutableIntStateOf(qbPrefs.getInt("qb_count_$bankName", 0)) }
    var qSize by remember(bankName) { mutableFloatStateOf(qbPrefs.getFloat("qb_q_font_size", 16f)) }

    val totalCount = bankQuestions.size
    val knowCount = bankQuestions.count { it.status.equals("know", true) }
    val confusionCount = bankQuestions.count { it.status.equals("confusion", true) || it.status.equals("review", true) }
    val dontKnowCount = bankQuestions.count { it.status.equals("dont_know", true) }
    val unratedCount = bankQuestions.count { it.status.isBlank() || it.status.equals("unrated", true) }

    val knowPercent = if (totalCount > 0) (knowCount * 100 / totalCount) else 0
    val confusionPercent = if (totalCount > 0) (confusionCount * 100 / totalCount) else 0
    val dontKnowPercent = if (totalCount > 0) (dontKnowCount * 100 / totalCount) else 0
    val unratedPercent = if (totalCount > 0) (unratedCount * 100 / totalCount) else 0

    val knowProgress = if (totalCount > 0) knowCount.toFloat() / totalCount.toFloat() else 0f
    val confusionProgress = if (totalCount > 0) confusionCount.toFloat() / totalCount.toFloat() else 0f
    val dontKnowProgress = if (totalCount > 0) dontKnowCount.toFloat() / totalCount.toFloat() else 0f
    val unratedProgress = if (totalCount > 0) unratedCount.toFloat() / totalCount.toFloat() else 0f

    val palette = LocalAppPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("qb_detail_view")
    ) {
        // Minimal iOS Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("qb_detail_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back to Question Banks",
                    tint = IndigoPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bankName,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$totalCount questions · $knowPercent% known",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete Bank",
                    tint = RoseError.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        // Statistics Rings + Slim Percentage Bar in a 16.dp White Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.surface,
            shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QBStatCircle(
                        title = "Know",
                        count = knowCount,
                        percentage = knowPercent,
                        progress = knowProgress,
                        strokeColor = EmeraldSuccess,
                        textColor = EmeraldSuccess,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onStartQuiz(bankName, "know", selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                        }
                    )
                    QBStatCircle(
                        title = "Review",
                        count = confusionCount,
                        percentage = confusionPercent,
                        progress = confusionProgress,
                        strokeColor = AmberWarning,
                        textColor = AmberWarning,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onStartQuiz(bankName, "confusion", selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                        }
                    )
                    QBStatCircle(
                        title = "Don't Know",
                        count = dontKnowCount,
                        percentage = dontKnowPercent,
                        progress = dontKnowProgress,
                        strokeColor = RoseError,
                        textColor = RoseError,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onStartQuiz(bankName, "dont_know", selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                        }
                    )
                    QBStatCircle(
                        title = "Unrated",
                        count = unratedCount,
                        percentage = unratedPercent,
                        progress = unratedProgress,
                        strokeColor = IndigoPrimary,
                        textColor = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onStartQuiz(bankName, "unrated", selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                        }
                    )
                }

                QBSegmentedPercentageBar(
                    knowProgress = knowProgress,
                    reviewProgress = confusionProgress,
                    dontKnowProgress = dontKnowProgress,
                    unratedProgress = unratedProgress,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Filters, Order, View Mode, Font Size & Practice
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            QuestionBankConfigView(
                questions = bankQuestions,
                selectedStatus = selectedStatus,
                onStatusChange = {
                    selectedStatus = it
                    qbPrefs.edit().putString("qb_status_$bankName", it).apply()
                },
                questionOrder = questionOrder,
                onOrderChange = {
                    questionOrder = it
                    qbPrefs.edit().putString("qb_question_order", it).apply()
                },
                quizViewMode = quizViewMode,
                onViewModeChange = {
                    quizViewMode = it
                    qbPrefs.edit().putString("qb_view_mode", it).apply()
                },
                selectedFilters1 = selectedF1,
                selectedFilters2 = selectedF2,
                selectedFilters3 = selectedF3,
                questionCount = questionCount,
                fontSize = qSize,
                onFontSizeChange = {
                    qSize = it
                    qbPrefs.edit().putFloat("qb_q_font_size", it).apply()
                },
                onFilter1Toggle = { opt ->
                    selectedF1 = if (opt in selectedF1) selectedF1 - opt else selectedF1 + opt
                    qbPrefs.edit().putStringSet("qb_f1_$bankName", selectedF1).apply()
                },
                onFilter1SelectAll = {
                    selectedF1 = bankQuestions.mapNotNull { it.filter1 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                    qbPrefs.edit().putStringSet("qb_f1_$bankName", selectedF1).apply()
                },
                onFilter1Clear = {
                    selectedF1 = emptySet()
                    qbPrefs.edit().putStringSet("qb_f1_$bankName", emptySet()).apply()
                },
                onFilter2Toggle = { opt ->
                    selectedF2 = if (opt in selectedF2) selectedF2 - opt else selectedF2 + opt
                    qbPrefs.edit().putStringSet("qb_f2_$bankName", selectedF2).apply()
                },
                onFilter2SelectAll = {
                    selectedF2 = bankQuestions.mapNotNull { it.filter2 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                    qbPrefs.edit().putStringSet("qb_f2_$bankName", selectedF2).apply()
                },
                onFilter2Clear = {
                    selectedF2 = emptySet()
                    qbPrefs.edit().putStringSet("qb_f2_$bankName", emptySet()).apply()
                },
                onFilter3Toggle = { opt ->
                    selectedF3 = if (opt in selectedF3) selectedF3 - opt else selectedF3 + opt
                    qbPrefs.edit().putStringSet("qb_f3_$bankName", selectedF3).apply()
                },
                onFilter3SelectAll = {
                    selectedF3 = bankQuestions.mapNotNull { it.filter3 }.map { it.trim() }.filter { it.isNotBlank() }.toSet()
                    qbPrefs.edit().putStringSet("qb_f3_$bankName", selectedF3).apply()
                },
                onFilter3Clear = {
                    selectedF3 = emptySet()
                    qbPrefs.edit().putStringSet("qb_f3_$bankName", emptySet()).apply()
                },
                onCountChange = {
                    questionCount = it
                    qbPrefs.edit().putInt("qb_count_$bankName", it).apply()
                },
                onDeleteBank = null,
                onStart = {
                    qbPrefs.edit()
                        .putString("qb_question_order", questionOrder)
                        .putString("qb_view_mode", quizViewMode)
                        .putInt("qb_question_count", questionCount)
                        .putFloat("qb_q_font_size", qSize)
                        .putString("qb_selected_status", selectedStatus)
                        .putString("qb_status_$bankName", selectedStatus)
                        .putStringSet("qb_f1_$bankName", selectedF1)
                        .putStringSet("qb_f2_$bankName", selectedF2)
                        .putStringSet("qb_f3_$bankName", selectedF3)
                        .putInt("qb_count_$bankName", questionCount)
                        .apply()
                    onStartQuiz(bankName, selectedStatus, selectedF1, selectedF2, selectedF3, questionCount, questionOrder, quizViewMode)
                }
            )
        }
    }
}

@Composable
internal fun QBStatCircle(
    title: String,
    count: Int,
    percentage: Int,
    progress: Float,
    strokeColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    circleSize: androidx.compose.ui.unit.Dp = 62.dp,
    onClick: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val isCompact = circleSize <= 42.dp
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(if (isCompact) 10.dp else 16.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = if (isCompact) 2.dp else 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(circleSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidthPx = (if (isCompact) 2.25.dp else 3.dp).toPx()
                val radius = (size.minDimension - strokeWidthPx) / 2f
                val centerOffset = center

                // 1. Surface filled center circle
                val innerRadius = radius - (strokeWidthPx / 2f) + 0.5f
                drawCircle(
                    color = palette.surface,
                    radius = maxOf(0f, innerRadius),
                    center = centerOffset
                )

                // 2. Inactive background track ring
                drawCircle(
                    color = strokeColor.copy(alpha = 0.14f),
                    radius = radius,
                    center = centerOffset,
                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                )

                // 3. Active circular percentage arc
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

            // In the center: count number and percentage
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = count.toString(),
                    fontFamily = PoppinsFontFamily,
                    fontSize = if (isCompact) 10.sp else 14.5.sp,
                    lineHeight = if (isCompact) 10.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Text(
                    text = "$percentage%",
                    fontFamily = PoppinsFontFamily,
                    fontSize = if (isCompact) 7.sp else 8.5.sp,
                    lineHeight = if (isCompact) 7.5.sp else 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = strokeColor.copy(alpha = 0.85f)
                )
            }
        }

        Spacer(modifier = Modifier.height(if (isCompact) 2.dp else 5.dp))

        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = if (isCompact) 9.5.sp else 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}


@Composable
internal fun QBStatCard(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (palette.isDark) palette.background else Color(0xFFF2F2F7))
            .then(
                if (onClick != null) Modifier.clickable { onClick() }
                else Modifier
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = count.toString(),
                fontFamily = PoppinsFontFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = title,
                fontFamily = PoppinsFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textMuted,
                maxLines = 1
            )
        }
    }
}


@Composable
internal fun SheetFilterCategoryButton(
    label: String,
    selectedCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val isFilterActive = selectedCount > 0
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = when {
            isFilterActive -> IndigoPrimary.copy(alpha = 0.11f)
            palette.isDark -> palette.background
            else -> Color(0xFFF2F2F7)
        },
        modifier = modifier.height(38.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                tint = if (isFilterActive) IndigoPrimary else palette.textMuted,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (isFilterActive) "${label.take(7)} ($selectedCount)" else label.take(9),
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = if (isFilterActive) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isFilterActive) IndigoPrimary else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AdminQBCatalogCard(
    item: RemoteCatalogItem,
    isAlreadyAdded: Boolean,
    isDownloading: Boolean,
    questionCount: Int? = null,
    blockingPackage: RemotePackageAdItem? = null,
    onAddToList: () -> Unit
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (palette.isDark) palette.background else Color(0xFFF7F8FA),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (blockingPackage != null) AmberWarning.copy(alpha = 0.14f)
                            else IndigoPrimary.copy(alpha = 0.11f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isAlreadyAdded -> Icons.Outlined.CheckCircle
                            blockingPackage != null -> Icons.Outlined.Lock
                            else -> Icons.Outlined.Quiz
                        },
                        contentDescription = null,
                        tint = if (blockingPackage != null) AmberWarning else IndigoPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = item.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isAlreadyAdded && questionCount != null) {
                        Text(
                            text = "$questionCount questions",
                            fontSize = 11.sp,
                            color = IndigoPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    } else if (blockingPackage != null) {
                        Text(
                            text = "Included in ${blockingPackage.title}",
                            fontSize = 11.sp,
                            color = AmberWarning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (item.subtitle.isNotBlank()) {
                        Text(
                            text = item.subtitle,
                            fontSize = 11.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isDownloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = IndigoPrimary
                )
            } else if (!isAlreadyAdded && blockingPackage != null) {
                OutlinedButton(
                    onClick = onAddToList,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("unlock_qb_${item.id}")
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Unlock", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AmberWarning)
                }
            } else if (!isAlreadyAdded) {
                Button(
                    onClick = onAddToList,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("add_qb_${item.id}")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(IndigoPrimary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Added",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuestionBankCatalogModal(
    catalogQBFiles: List<RemoteCatalogItem>,
    banksMap: Map<String, List<QuestionBankEntity>>,
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    downloadingCourseFileIds: Set<String>,
    isRefreshingCatalog: Boolean,
    catalogLoadError: String?,
    isUserSignedIn: Boolean,
    onRefreshCatalog: () -> Unit,
    onOpenLogin: () -> Unit = {},
    onDownloadCatalogQB: (RemoteCatalogItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val qbLinks = remember(banksMap, catalogQBFiles) {
        AdminVisibilityPrefsStore.loadLinksForModule(context, "qb")
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Question Bank Catalog",
                            fontFamily = PoppinsFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = SlateText
                        )
                        Text(
                            text = "Active Admin question banks • Tap Add to download.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.5.sp,
                            color = SlateMuted
                        )
                    }
                    IconButton(
                        onClick = onRefreshCatalog,
                        enabled = !isRefreshingCatalog,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF1F5F9))
                    ) {
                        if (isRefreshingCatalog) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = IndigoPrimary
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Refresh",
                                tint = IndigoPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = SlateBorder)

                when {
                    catalogLoadError != null && catalogQBFiles.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = catalogLoadError,
                                fontSize = 12.sp,
                                color = RoseError,
                                textAlign = TextAlign.Center
                            )
                            FilledTonalButton(
                                onClick = onRefreshCatalog,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = IndigoPrimary.copy(alpha = 0.11f),
                                    contentColor = IndigoPrimary
                                )
                            ) {
                                Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    isRefreshingCatalog && catalogQBFiles.isEmpty() -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = IndigoPrimary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Loading active question banks...", fontSize = 12.5.sp, color = SlateMuted)
                        }
                    }
                    catalogQBFiles.isEmpty() -> {
                        val hasPaidQbPackages = packageAds.any { it.isActive && !it.isFreePackage && it.qbIds.isNotEmpty() }
                        Text(
                            text = if (hasPaidQbPackages) {
                                "Only Question Banks in Free or Purchased Packages are shown. Unlock paid Question Banks from Packages on Home."
                            } else {
                                "No Question Banks included in active Free or Purchased Packages yet."
                            },
                            fontSize = 12.5.sp,
                            color = SlateMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp, horizontal = 8.dp)
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(catalogQBFiles.distinctBy { it.id }, key = { "modal_qb_${it.id}" }) { item ->
                                val isDownloading = item.id in downloadingCourseFileIds
                                val matchedEntry = banksMap.entries.firstOrNull { (bankName, _) ->
                                    AdminVisibilityFilter.matchesCatalogItem(
                                        localId = bankName,
                                        localTitle = bankName,
                                        localRef = "",
                                        linkMeta = qbLinks[bankName],
                                        item = item
                                    )
                                }
                                val isAlreadyAdded = matchedEntry != null
                                val bankQuestionCount = matchedEntry?.value?.size
                                val blockingPackage = remember(item, packageAds, packageEntitlements, isAlreadyAdded) {
                                    PackageAccessResolver.findBlockingPackageForQb(
                                        item = item,
                                        packages = packageAds,
                                        entitlements = packageEntitlements,
                                        alreadyInstalledLocally = isAlreadyAdded
                                    )
                                }

                                AdminQBCatalogCard(
                                    item = item,
                                    isAlreadyAdded = isAlreadyAdded,
                                    isDownloading = isDownloading,
                                    questionCount = bankQuestionCount,
                                    blockingPackage = blockingPackage,
                                    onAddToList = {
                                        if (blockingPackage != null) {
                                            if (blockingPackage.actionUrl.isNotBlank()) {
                                                openExternalPackageCheckoutUrl(context, blockingPackage.actionUrl)
                                            }
                                        } else {
                                            onDownloadCatalogQB(item)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = SlateBorder)

                // Close Button
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier.fillMaxWidth().height(38.dp)
                ) {
                    Text(
                        text = "Close",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}


@Composable
internal fun QuestionBankConfigView(
    questions: List<QuestionBankEntity>,
    selectedStatus: String,
    onStatusChange: (String) -> Unit,
    questionOrder: String,
    onOrderChange: (String) -> Unit,
    quizViewMode: String,
    onViewModeChange: (String) -> Unit,
    selectedFilters1: Set<String>,
    selectedFilters2: Set<String>,
    selectedFilters3: Set<String>,
    questionCount: Int,
    fontSize: Float = 16f,
    onFontSizeChange: (Float) -> Unit = {},
    onFilter1Toggle: (String) -> Unit,
    onFilter1SelectAll: () -> Unit = {},
    onFilter1Clear: () -> Unit,
    onFilter2Toggle: (String) -> Unit,
    onFilter2SelectAll: () -> Unit = {},
    onFilter2Clear: () -> Unit,
    onFilter3Toggle: (String) -> Unit,
    onFilter3SelectAll: () -> Unit = {},
    onFilter3Clear: () -> Unit,
    onCountChange: (Int) -> Unit,
    onDeleteBank: (() -> Unit)? = null,
    onStart: () -> Unit
) {
    val f1Label = questions.mapNotNull { it.filter1Label }.firstOrNull { it.isNotBlank() }
        ?: questions.firstOrNull()?.filter1Label?.ifBlank { "Course" } ?: "Course"
    val f2Label = questions.mapNotNull { it.filter2Label }.firstOrNull { it.isNotBlank() }
        ?: questions.firstOrNull()?.filter2Label?.ifBlank { "Q.type" } ?: "Q.type"
    val f3Label = questions.mapNotNull { it.filter3Label }.firstOrNull { it.isNotBlank() }
        ?: questions.firstOrNull()?.filter3Label?.ifBlank { "Session" } ?: "Session"

    val f1Values = remember(questions) {
        questions.mapNotNull { it.filter1 }.map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val f2Values = remember(questions) {
        questions.mapNotNull { it.filter2 }.map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val f3Values = remember(questions) {
        questions.mapNotNull { it.filter3 }.map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val matchedCount = remember(questions, selectedStatus, selectedFilters1, selectedFilters2, selectedFilters3) {
        questions.count { q ->
            val statusMatches = when (selectedStatus) {
                "all" -> true
                "know" -> (q.status ?: "").trim().lowercase() == "know"
                "almost_learned" -> (q.status ?: "").trim().lowercase() == "almost_learned"
                "confusion" -> (q.status ?: "").trim().lowercase() in listOf("confusion", "review")
                "dont_know" -> (q.status ?: "").trim().lowercase() == "dont_know"
                "unrated" -> (q.status ?: "").trim().isBlank() || (q.status ?: "").trim().lowercase() == "unrated"
                else -> true
            }
            statusMatches &&
            (selectedFilters1.isEmpty() || (q.filter1 != null && q.filter1 in selectedFilters1)) &&
            (selectedFilters2.isEmpty() || (q.filter2 != null && q.filter2 in selectedFilters2)) &&
            (selectedFilters3.isEmpty() || (q.filter3 != null && q.filter3 in selectedFilters3))
        }
    }

    var isGridFilterDialogOpen by remember { mutableStateOf(false) }
    var activeGridTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        // 1. Question Order & View Mode (Side-by-side compact dropdown row)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Order Dropdown
            val palette = LocalAppPalette.current
            val softChipBg = if (palette.isDark) palette.background else Color(0xFFF2F2F7)
            var orderMenuExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    onClick = { orderMenuExpanded = true },
                    shape = RoundedCornerShape(10.dp),
                    color = softChipBg,
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Order:",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                            Text(
                                text = if (questionOrder == "random") "Random" else "Serial",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = orderMenuExpanded,
                    onDismissRequest = { orderMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Serial Order", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                        onClick = {
                            onOrderChange("serial")
                            orderMenuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Random Order", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                        onClick = {
                            onOrderChange("random")
                            orderMenuExpanded = false
                        }
                    )
                }
            }

            // View Mode Dropdown
            var viewMenuExpanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    onClick = { viewMenuExpanded = true },
                    shape = RoundedCornerShape(10.dp),
                    color = softChipBg,
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "View:",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                color = palette.textMuted
                            )
                            Text(
                                text = when (quizViewMode) {
                                    "one_by_one" -> "1-by-1"
                                    "reels" -> "Reels"
                                    else -> "Scroll"
                                },
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                DropdownMenu(
                    expanded = viewMenuExpanded,
                    onDismissRequest = { viewMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Scroll View", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                        onClick = {
                            onViewModeChange("continuous")
                            viewMenuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("1-by-1 View", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                        onClick = {
                            onViewModeChange("one_by_one")
                            viewMenuExpanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Reels Style", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                        onClick = {
                            onViewModeChange("reels")
                            viewMenuExpanded = false
                        }
                    )
                }
            }
        }

        // 2. Status Filter (5 iconized buttons)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Status",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SlateMuted
            )

            val palette = LocalAppPalette.current
            MinimalStatusIconRow(
                options = buildStandardStatusOptions(unratedColor = palette.textPrimary),
                isOptionSelected = { selectedStatus == it },
                onSelect = onStatusChange,
                buttonHeight = 44.dp,
                spacing = 8.dp
            )
        }

        // 3. Sheet Filters
        if (f1Values.isNotEmpty() || f2Values.isNotEmpty() || f3Values.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sheet Filters",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateMuted
                    )
                    if (selectedFilters1.isNotEmpty() || selectedFilters2.isNotEmpty() || selectedFilters3.isNotEmpty()) {
                        Text(
                            text = "Reset All",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IndigoPrimary,
                            modifier = Modifier.clickable {
                                onFilter1Clear()
                                onFilter2Clear()
                                onFilter3Clear()
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SheetFilterCategoryButton(
                        label = f1Label,
                        selectedCount = selectedFilters1.size,
                        onClick = {
                            activeGridTab = 0
                            isGridFilterDialogOpen = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SheetFilterCategoryButton(
                        label = f2Label,
                        selectedCount = selectedFilters2.size,
                        onClick = {
                            activeGridTab = 1
                            isGridFilterDialogOpen = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SheetFilterCategoryButton(
                        label = f3Label,
                        selectedCount = selectedFilters3.size,
                        onClick = {
                            activeGridTab = 2
                            isGridFilterDialogOpen = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Questions Count Selector (5, 10, 15, +5, All)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Questions",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SlateMuted
            )
            val isAllSelected = questionCount <= 0 || (matchedCount > 0 && questionCount >= matchedCount)
            val countOptions = buildList {
                add("5" to { onCountChange(5) })
                add("10" to { onCountChange(10) })
                add("15" to { onCountChange(15) })
                if (questionCount > 15 && !isAllSelected) {
                    add("$questionCount" to {})
                }
                add("+5" to {
                    val current = if (questionCount > 0) questionCount else 15
                    val next = if (matchedCount > 0) (current + 5).coerceAtMost(matchedCount) else current + 5
                    onCountChange(next)
                })
                add((if (matchedCount > 0) "All ($matchedCount)" else "All") to { onCountChange(0) })
            }
            MinimalOptionGrid(
                items = countOptions,
                columns = 3,
                itemLabel = { it.first },
                isItemSelected = { (label, _) ->
                    when {
                        label == "+5" -> false
                        label.startsWith("All") -> isAllSelected
                        else -> label.toIntOrNull() == questionCount
                    }
                },
                onItemClick = { (_, action) -> action() },
                minTileHeight = 38.dp
            )
        }

        // 5. Font Size Customization
        QbFontSizeStepperRow(
            label = "Question Font Size",
            sizeSp = fontSize,
            minSp = 12f,
            maxSp = 26f,
            onSizeChange = onFontSizeChange
        )

        Spacer(modifier = Modifier.height(2.dp))

        // 5. Start Practice Button with count info
        val effectiveCount = if (questionCount <= 0 || questionCount > matchedCount) matchedCount else questionCount
        Button(
            onClick = onStart,
            enabled = matchedCount > 0,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (matchedCount > 0) Modifier.background(Brush.horizontalGradient(listOf(IndigoPrimary, IndigoSecondary)))
                    else Modifier
                )
                .testTag("start_qb_test_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (matchedCount > 0) Color.Transparent else LocalAppPalette.current.border,
                contentColor = Color.White
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
        ) {
            Text(
                text = if (matchedCount > 0) "Start Practice ($effectiveCount of $matchedCount Qs)" else "No Questions Match",
                fontFamily = PoppinsFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        }

        // 6. Delete QB File Option (Positioned at bottom to prevent accidental clicks)
        if (onDeleteBank != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDeleteBank,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete QB File",
                        tint = RoseError.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Delete Question Bank",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        color = RoseError.copy(alpha = 0.85f),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    if (isGridFilterDialogOpen) {
        SheetFilterGridSelectionDialog(
            initialTab = activeGridTab,
            f1Label = f1Label,
            f1Values = f1Values,
            selectedFilters1 = selectedFilters1,
            onFilter1Toggle = onFilter1Toggle,
            onFilter1SelectAll = onFilter1SelectAll,
            onFilter1Clear = onFilter1Clear,
            f2Label = f2Label,
            f2Values = f2Values,
            selectedFilters2 = selectedFilters2,
            onFilter2Toggle = onFilter2Toggle,
            onFilter2SelectAll = onFilter2SelectAll,
            onFilter2Clear = onFilter2Clear,
            f3Label = f3Label,
            f3Values = f3Values,
            selectedFilters3 = selectedFilters3,
            onFilter3Toggle = onFilter3Toggle,
            onFilter3SelectAll = onFilter3SelectAll,
            onFilter3Clear = onFilter3Clear,
            onDismiss = { isGridFilterDialogOpen = false }
        )
    }
}


@Composable
internal fun CompactFilterMenuButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    options: List<String>,
    selectedOptions: Set<String>,
    onToggleOption: (String) -> Unit,
    onClearOption: () -> Unit,
    onOpenGrid: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    var expanded by remember { mutableStateOf(false) }
    val isFilterActive = selectedOptions.isNotEmpty()

    Box(modifier = modifier) {
        Surface(
            onClick = { if (options.isNotEmpty()) expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = when {
                isFilterActive -> IndigoPrimary.copy(alpha = 0.11f)
                palette.isDark -> palette.background
                else -> Color(0xFFF2F2F7)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (isFilterActive) IndigoPrimary else SlateMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = if (isFilterActive) "${label.take(7)} (${selectedOptions.size})" else label.take(9),
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    fontWeight = if (isFilterActive) FontWeight.Bold else FontWeight.Medium,
                    color = if (isFilterActive) IndigoPrimary else SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 180.dp, max = 280.dp)
                .background(Color.White)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = IndigoPrimary
                )
                if (isFilterActive) {
                    Text(
                        text = "Clear",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RoseError,
                        modifier = Modifier.clickable {
                            onClearOption()
                            expanded = false
                        }
                    )
                }
            }
            HorizontalDivider(color = SlateBorder)
            if (onOpenGrid != null) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Select in Grid View",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = IndigoPrimary
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onOpenGrid()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                )
                HorizontalDivider(color = SlateBorder)
            }
            options.forEach { opt ->
                val isChecked = opt in selectedOptions
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { onToggleOption(opt) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = IndigoPrimary,
                                    uncheckedColor = SlateBorder
                                ),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = opt,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                color = SlateText
                            )
                        }
                    },
                    onClick = { onToggleOption(opt) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}


@Composable
internal fun QuestionBankCountDropdown(
    questionCount: Int,
    maxAvailable: Int,
    onCountChange: (Int) -> Unit
) {
    val palette = LocalAppPalette.current
    var expanded by remember { mutableStateOf(false) }
    val baseOptions = listOf(5, 10, 15, 20, 25, 30)
    val countOptions = (baseOptions + listOf(maxAvailable).filter { it > 0 }).distinct().sorted()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Outlined.Quiz, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(15.dp))
            Text(
                text = "Number of Questions",
                fontFamily = PoppinsFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Surface(
                onClick = { expanded = !expanded },
                shape = RoundedCornerShape(12.dp),
                color = if (expanded) IndigoPrimary.copy(alpha = 0.11f) else if (palette.isDark) palette.background else Color(0xFFF2F2F7),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val countText = if (questionCount >= maxAvailable && maxAvailable > 0) {
                        "All Available ($maxAvailable Questions)"
                    } else {
                        "$questionCount Questions"
                    }

                    Text(
                        text = countText,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IndigoPrimary
                    )

                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Select question count",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .background(Color.White)
            ) {
                countOptions.forEach { cnt ->
                    val isChecked = (questionCount == cnt)
                    val label = if (cnt == maxAvailable && maxAvailable > 0 && maxAvailable !in baseOptions) {
                        "All Available Questions ($cnt)"
                    } else {
                        "$cnt Questions"
                    }
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isChecked) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                                } else {
                                    Spacer(modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = label,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isChecked) IndigoPrimary else SlateText
                                )
                            }
                        },
                        onClick = {
                            onCountChange(cnt)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}


private data class SheetFilterTabInfo(
    val id: Int,
    val label: String,
    val options: List<String>,
    val selected: Set<String>,
    val onToggle: (String) -> Unit,
    val onSelectAll: () -> Unit,
    val onClear: () -> Unit
)

@Composable
internal fun SheetFilterGridSelectionDialog(
    initialTab: Int = 0,
    f1Label: String,
    f1Values: List<String>,
    selectedFilters1: Set<String>,
    onFilter1Toggle: (String) -> Unit,
    onFilter1SelectAll: () -> Unit = {},
    onFilter1Clear: () -> Unit = {},
    f2Label: String,
    f2Values: List<String>,
    selectedFilters2: Set<String>,
    onFilter2Toggle: (String) -> Unit,
    onFilter2SelectAll: () -> Unit = {},
    onFilter2Clear: () -> Unit = {},
    f3Label: String,
    f3Values: List<String>,
    selectedFilters3: Set<String>,
    onFilter3Toggle: (String) -> Unit,
    onFilter3SelectAll: () -> Unit = {},
    onFilter3Clear: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val tabs = remember(
        f1Label, f1Values, selectedFilters1,
        f2Label, f2Values, selectedFilters2,
        f3Label, f3Values, selectedFilters3
    ) {
        val list = mutableListOf<SheetFilterTabInfo>()
        if (f1Values.isNotEmpty()) {
            list.add(SheetFilterTabInfo(0, f1Label, f1Values, selectedFilters1, onFilter1Toggle, onFilter1SelectAll, onFilter1Clear))
        }
        if (f2Values.isNotEmpty()) {
            list.add(SheetFilterTabInfo(1, f2Label, f2Values, selectedFilters2, onFilter2Toggle, onFilter2SelectAll, onFilter2Clear))
        }
        if (f3Values.isNotEmpty()) {
            list.add(SheetFilterTabInfo(2, f3Label, f3Values, selectedFilters3, onFilter3Toggle, onFilter3SelectAll, onFilter3Clear))
        }
        list
    }

    if (tabs.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    var selectedTabIndex by remember(initialTab) {
        val targetIdx = tabs.indexOfFirst { it.id == initialTab }
        mutableIntStateOf(if (targetIdx >= 0) targetIdx else 0)
    }
    val currentTab = tabs.getOrElse(selectedTabIndex) { tabs[0] }
    var searchQuery by remember(currentTab.id) { mutableStateOf("") }

    val filteredOptions = remember(currentTab.options, searchQuery) {
        if (searchQuery.isBlank()) currentTab.options
        else currentTab.options.filter { it.contains(searchQuery.trim(), ignoreCase = true) }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(IndigoLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Sheet Filter Grid",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateText
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = SlateMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Category Tabs (if more than 1 category)
                if (tabs.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF1F5F9))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tabs.forEachIndexed { idx, tab ->
                            val isSelected = (idx == selectedTabIndex)
                            Surface(
                                onClick = {
                                    selectedTabIndex = idx
                                    searchQuery = ""
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) IndigoPrimary else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = if (tab.selected.isNotEmpty()) "${tab.label} (${tab.selected.size})" else tab.label,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Color.White else SlateText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Search box if more than 4 items
                if (currentTab.options.size > 4) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                text = "Search ${currentTab.label}...",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                color = SlateMuted
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = null,
                                tint = SlateMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = SlateMuted, modifier = Modifier.size(14.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = IndigoPrimary,
                            unfocusedBorderColor = SlateBorder,
                            focusedContainerColor = Color(0xFFF8FAFC),
                            unfocusedContainerColor = Color(0xFFF8FAFC)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    )
                }

                // Summary and Quick Actions: Select All & Clear
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${currentTab.selected.size} of ${currentTab.options.size} selected",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (currentTab.selected.isNotEmpty()) IndigoPrimary else SlateMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Select All",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndigoPrimary,
                            modifier = Modifier.clickable { currentTab.onSelectAll() }
                        )
                        if (currentTab.selected.isNotEmpty()) {
                            Text(
                                text = "Clear",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RoseError,
                                modifier = Modifier.clickable { currentTab.onClear() }
                            )
                        }
                    }
                }

                // The 2-Column Grid of Option Chips
                if (filteredOptions.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No options match \"$searchQuery\"" else "No options available",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = SlateMuted
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 300.dp)
                    ) {
                        items(filteredOptions.size) { index ->
                            val opt = filteredOptions[index]
                            val isChecked = opt in currentTab.selected
                            MinimalGridTile(
                                label = opt,
                                selected = isChecked,
                                onClick = { currentTab.onToggle(opt) },
                                showCheckWhenSelected = true,
                                minHeight = 44.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Done Button
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        text = "Apply & Done",
                        fontFamily = PoppinsFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun QbTypographyFilterDialog(
    questionFontSize: Float,
    answerFontSize: Float,
    explanationFontSize: Float,
    questionFont: String,
    answerFont: String,
    explanationFont: String,
    questionOrder: String = "serial",
    onOrderChange: (String) -> Unit = {},
    quizViewMode: String = "continuous",
    onViewModeChange: (String) -> Unit = {},
    questionCount: Int = 0,
    onQuestionCountChange: (Int) -> Unit = {},
    totalAvailableQuestions: Int = 0,
    selectedStatuses: Set<String> = emptySet(),
    onStatusToggle: (String) -> Unit = {},
    onStatusClear: () -> Unit = {},
    f1Label: String = "Course",
    f1Values: List<String> = emptyList(),
    selectedFilters1: Set<String> = emptySet(),
    onFilter1Toggle: (String) -> Unit = {},
    onFilter1SelectAll: () -> Unit = {},
    onFilter1Clear: () -> Unit = {},
    f2Label: String = "Q.type",
    f2Values: List<String> = emptyList(),
    selectedFilters2: Set<String> = emptySet(),
    onFilter2Toggle: (String) -> Unit = {},
    onFilter2SelectAll: () -> Unit = {},
    onFilter2Clear: () -> Unit = {},
    f3Label: String = "Session",
    f3Values: List<String> = emptyList(),
    selectedFilters3: Set<String> = emptySet(),
    onFilter3Toggle: (String) -> Unit = {},
    onFilter3SelectAll: () -> Unit = {},
    onFilter3Clear: () -> Unit = {},
    showQuestionFilters: Boolean = true,
    onApplySettings: (qSize: Float, aSize: Float, eSize: Float, qFont: String, aFont: String, eFont: String) -> Unit,
    onDismiss: () -> Unit
) {
    var qSize by remember { mutableFloatStateOf(questionFontSize) }
    var aSize by remember { mutableFloatStateOf(answerFontSize) }
    var eSize by remember { mutableFloatStateOf(explanationFontSize) }
    var qFontState by remember { mutableStateOf(questionFont) }
    var aFontState by remember { mutableStateOf(answerFont) }
    var eFontState by remember { mutableStateOf(explanationFont) }
    var isGridFilterDialogOpen by remember { mutableStateOf(false) }
    var activeGridTab by remember { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = {
            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
            onDismiss()
        }
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header: Minimal close button on top right, no redundant title text
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
                            onDismiss()
                        },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = SlateMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 1. Question Order & View Mode (Side-by-side compact dropdown row)
                val dialogPalette = LocalAppPalette.current
                val dialogChipBg = if (dialogPalette.isDark) dialogPalette.background else Color(0xFFF2F2F7)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Order Dropdown
                    var orderMenuExpanded by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = { orderMenuExpanded = true },
                            shape = RoundedCornerShape(10.dp),
                            color = dialogChipBg,
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Order:",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.sp,
                                        color = dialogPalette.textMuted
                                    )
                                    Text(
                                        text = if (questionOrder == "random") "Random" else "Serial",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = dialogPalette.textPrimary
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDropDown,
                                    contentDescription = null,
                                    tint = dialogPalette.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = orderMenuExpanded,
                            onDismissRequest = { orderMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Serial Order", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                                onClick = {
                                    onOrderChange("serial")
                                    orderMenuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Random Order", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                                onClick = {
                                    onOrderChange("random")
                                    orderMenuExpanded = false
                                }
                            )
                        }
                    }

                    // View Mode Dropdown
                    var viewMenuExpanded by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = { viewMenuExpanded = true },
                            shape = RoundedCornerShape(10.dp),
                            color = dialogChipBg,
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "View:",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.sp,
                                        color = dialogPalette.textMuted
                                    )
                                    Text(
                                        text = if (quizViewMode == "one_by_one") "1-by-1" else "Scroll",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = dialogPalette.textPrimary
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.ArrowDropDown,
                                    contentDescription = null,
                                    tint = dialogPalette.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = viewMenuExpanded,
                            onDismissRequest = { viewMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Scroll View", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                                onClick = {
                                    onViewModeChange("continuous")
                                    viewMenuExpanded = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("1-by-1 View", fontFamily = PoppinsFontFamily, fontSize = 12.sp) },
                                onClick = {
                                    onViewModeChange("one_by_one")
                                    viewMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                // 2. Questions Count Selector & 4. Status Category (Question Bank only)
                if (showQuestionFilters) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Questions",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateMuted
                    )
                    val isAllSelected = questionCount <= 0 || (totalAvailableQuestions > 0 && questionCount >= totalAvailableQuestions)
                    val countOptions = buildList {
                        add("5" to { onQuestionCountChange(5) })
                        add("10" to { onQuestionCountChange(10) })
                        add("15" to { onQuestionCountChange(15) })
                        if (questionCount > 15 && !isAllSelected) {
                            add("$questionCount" to {})
                        }
                        add("+5" to {
                            val current = if (questionCount > 0) questionCount else 15
                            val next = if (totalAvailableQuestions > 0) (current + 5).coerceAtMost(totalAvailableQuestions) else current + 5
                            onQuestionCountChange(next)
                        })
                        add((if (totalAvailableQuestions > 0) "All ($totalAvailableQuestions)" else "All") to { onQuestionCountChange(0) })
                    }
                    MinimalOptionGrid(
                        items = countOptions,
                        columns = 3,
                        itemLabel = { it.first },
                        isItemSelected = { (label, _) ->
                            when {
                                label == "+5" -> false
                                label.startsWith("All") -> isAllSelected
                                else -> label.toIntOrNull() == questionCount
                            }
                        },
                        onItemClick = { (_, action) -> action() },
                        minTileHeight = 38.dp
                    )
                }

                // 4. Status Category (Iconized buttons matching Flashcard/Widget control)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Status",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateMuted
                        )
                        if (selectedStatuses.isNotEmpty() && "all" !in selectedStatuses) {
                            Text(
                                text = "Clear",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IndigoPrimary,
                                modifier = Modifier.clickable { onStatusClear() }
                            )
                        }
                    }

                    val palette = LocalAppPalette.current
                    MinimalStatusIconRow(
                        options = buildStandardStatusOptions(unratedColor = palette.textPrimary),
                        isOptionSelected = { stKey ->
                            if (stKey == "all") {
                                selectedStatuses.isEmpty() || "all" in selectedStatuses
                            } else {
                                stKey in selectedStatuses && "all" !in selectedStatuses
                            }
                        },
                        onSelect = { stKey ->
                            if (stKey == "all") {
                                onStatusClear()
                            } else {
                                onStatusToggle(stKey)
                            }
                        },
                        buttonHeight = 44.dp,
                        spacing = 8.dp
                    )
                }
                }

                // 5. Sheet Filters
                if (showQuestionFilters && (f1Values.isNotEmpty() || f2Values.isNotEmpty() || f3Values.isNotEmpty())) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sheet Filters",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SlateMuted
                            )
                            if (selectedFilters1.isNotEmpty() || selectedFilters2.isNotEmpty() || selectedFilters3.isNotEmpty()) {
                                Text(
                                    text = "Reset All",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = IndigoPrimary,
                                    modifier = Modifier.clickable {
                                        onFilter1Clear()
                                        onFilter2Clear()
                                        onFilter3Clear()
                                    }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SheetFilterCategoryButton(
                                label = f1Label,
                                selectedCount = selectedFilters1.size,
                                onClick = {
                                    activeGridTab = 0
                                    isGridFilterDialogOpen = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            SheetFilterCategoryButton(
                                label = f2Label,
                                selectedCount = selectedFilters2.size,
                                onClick = {
                                    activeGridTab = 1
                                    isGridFilterDialogOpen = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            SheetFilterCategoryButton(
                                label = f3Label,
                                selectedCount = selectedFilters3.size,
                                onClick = {
                                    activeGridTab = 2
                                    isGridFilterDialogOpen = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 6. Font Size Customization (Question, Options, Explanation)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Font Size",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateMuted
                    )
                    QbFontSizeStepperRow(
                        label = "Question",
                        sizeSp = qSize,
                        minSp = 12f,
                        maxSp = 26f,
                        onSizeChange = { next ->
                            qSize = next
                            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
                        }
                    )
                    QbFontSizeStepperRow(
                        label = "Options",
                        sizeSp = aSize,
                        minSp = 11f,
                        maxSp = 22f,
                        onSizeChange = { next ->
                            aSize = next
                            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
                        }
                    )
                    QbFontSizeStepperRow(
                        label = "Explanation",
                        sizeSp = eSize,
                        minSp = 10f,
                        maxSp = 20f,
                        onSizeChange = { next ->
                            eSize = next
                            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
                        }
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Action Buttons: Reset Defaults & Done
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            qSize = 16f
                            aSize = 14f
                            eSize = 12f
                            qFontState = "auto"
                            aFontState = "auto"
                            eFontState = "auto"
                            onStatusClear()
                            onFilter1Clear()
                            onFilter2Clear()
                            onFilter3Clear()
                            onOrderChange("serial")
                        }
                    ) {
                        Text(
                            text = "Reset Defaults",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = SlateMuted
                        )
                    }

                    Button(
                        onClick = {
                            onApplySettings(qSize, aSize, eSize, qFontState, aFontState, eFontState)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Done",
                            fontFamily = PoppinsFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }
    }

    if (isGridFilterDialogOpen) {
        SheetFilterGridSelectionDialog(
            initialTab = activeGridTab,
            f1Label = f1Label,
            f1Values = f1Values,
            selectedFilters1 = selectedFilters1,
            onFilter1Toggle = onFilter1Toggle,
            onFilter1SelectAll = onFilter1SelectAll,
            onFilter1Clear = onFilter1Clear,
            f2Label = f2Label,
            f2Values = f2Values,
            selectedFilters2 = selectedFilters2,
            onFilter2Toggle = onFilter2Toggle,
            onFilter2SelectAll = onFilter2SelectAll,
            onFilter2Clear = onFilter2Clear,
            f3Label = f3Label,
            f3Values = f3Values,
            selectedFilters3 = selectedFilters3,
            onFilter3Toggle = onFilter3Toggle,
            onFilter3SelectAll = onFilter3SelectAll,
            onFilter3Clear = onFilter3Clear,
            onDismiss = { isGridFilterDialogOpen = false }
        )
    }
}

@Composable
private fun QbFontSizeStepperRow(
    label: String,
    sizeSp: Float,
    minSp: Float,
    maxSp: Float,
    onSizeChange: (Float) -> Unit
) {
    val palette = LocalAppPalette.current
    val chipBg = if (palette.isDark) palette.background else Color(0xFFF2F2F7)
    val currentInt = sizeSp.toInt().coerceIn(minSp.toInt(), maxSp.toInt())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(chipBg)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = PoppinsFontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = { if (currentInt > minSp.toInt()) onSizeChange((currentInt - 1).toFloat()) },
                enabled = currentInt > minSp.toInt(),
                shape = CircleShape,
                color = palette.surface,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("qb_font_dec_${label.lowercase().replace(" ", "_")}")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "Decrease $label",
                        tint = if (currentInt > minSp.toInt()) IndigoPrimary else palette.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Text(
                text = "${currentInt}sp",
                fontFamily = PoppinsFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = IndigoPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 38.dp)
            )
            Surface(
                onClick = { if (currentInt < maxSp.toInt()) onSizeChange((currentInt + 1).toFloat()) },
                enabled = currentInt < maxSp.toInt(),
                shape = CircleShape,
                color = palette.surface,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("qb_font_inc_${label.lowercase().replace(" ", "_")}")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Increase $label",
                        tint = if (currentInt < maxSp.toInt()) IndigoPrimary else palette.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

