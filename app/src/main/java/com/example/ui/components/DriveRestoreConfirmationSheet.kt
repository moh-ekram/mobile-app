package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.backup.DriveBackupDomain
import com.example.data.backup.DriveBackupManifest
import com.example.data.backup.GoogleDriveBackupClient
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal confirmation bottom sheet shown when a Google Drive backup is detected
 * (automatically on sign-in or manually from Settings → Backup).
 * Lets the user review backup metadata and choose which separate domain files to restore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveRestoreConfirmationSheet(
    manifest: DriveBackupManifest,
    isRestoring: Boolean,
    onConfirmRestore: (Set<DriveBackupDomain>) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val availableDomains = remember(manifest) {
        DriveBackupDomain.entries.filter { it in manifest.availableDomains }
            .ifEmpty { DriveBackupDomain.entries }
    }
    var selectedDomains by remember(manifest) {
        mutableStateOf(availableDomains.toSet())
    }
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val timestampLabel = remember(manifest.timestamp) {
        if (manifest.timestamp > 0L) dateFormat.format(Date(manifest.timestamp)) else "Recent backup"
    }
    val metaLine = remember(timestampLabel, manifest.deviceName) {
        if (manifest.deviceName.isNotBlank()) "$timestampLabel · ${manifest.deviceName}" else timestampLabel
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isRestoring) onDismiss() },
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(IndigoPrimary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = "Google Drive backup found",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Restore from Google Drive?",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = metaLine,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Google Drive / ${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}",
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.6f))

            availableDomains.forEachIndexed { index, domain ->
                val isChecked = domain in selectedDomains
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp)
                        .clickable(enabled = !isRestoring) {
                            selectedDomains = if (isChecked) {
                                selectedDomains - domain
                            } else {
                                selectedDomains + domain
                            }
                        }
                        .padding(vertical = 10.dp)
                        .testTag("drive_restore_domain_${domain.key}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = if (!isRestoring) {
                            { checked ->
                                selectedDomains = if (checked) selectedDomains + domain else selectedDomains - domain
                            }
                        } else null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = IndigoPrimary,
                            uncheckedColor = palette.textMuted
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = domain.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                        Text(
                            text = manifest.domainSummary(domain),
                            fontSize = 12.sp,
                            color = palette.textMuted
                        )
                        Text(
                            text = domain.fileName,
                            fontSize = 11.sp,
                            color = palette.textMuted.copy(alpha = 0.72f)
                        )
                    }
                }
                if (index < availableDomains.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.45f))
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "You can also restore anytime later from Settings → Backup.",
                fontSize = 12.sp,
                color = palette.textMuted
            )

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isRestoring,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("drive_restore_dismiss_button")
                ) {
                    Text(
                        text = "Not Now",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }

                Button(
                    onClick = { onConfirmRestore(selectedDomains) },
                    enabled = !isRestoring && selectedDomains.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("drive_restore_confirm_button")
                ) {
                    if (isRestoring) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Restoring...", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            text = "Restore (${selectedDomains.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean, non-intrusive one-time prompt shown after signing in with Google so the user can
 * authorize automatic Google Drive backup without having to manually create or select a folder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveConnectOfferSheet(
    accountEmail: String,
    onConnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        contentColor = palette.textPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(IndigoPrimary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudUpload,
                        contentDescription = "Auto-backup to Google Drive",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Backup to Google Drive",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    if (accountEmail.isNotBlank()) {
                        Text(
                            text = accountEmail,
                            fontSize = 12.sp,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Memorizer can automatically create a visible \"${GoogleDriveBackupClient.BACKUP_FOLDER_NAME}\" folder in your Google Drive and save separate files for Course Progress, Question Bank, Articles & Settings, and Book Notes.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = palette.textPrimary.copy(alpha = 0.88f)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "If you already have a backup in Drive, we will ask for your confirmation before restoring. You can manage or turn this off anytime in Settings → Backup.",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = palette.textMuted
            )

            Spacer(modifier = Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("drive_connect_offer_dismiss_button")
                ) {
                    Text(
                        text = "Later",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }

                Button(
                    onClick = onConnect,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("drive_connect_offer_confirm_button")
                ) {
                    Text(
                        text = "Connect Drive",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
