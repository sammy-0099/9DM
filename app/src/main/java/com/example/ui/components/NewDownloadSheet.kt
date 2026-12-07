package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.DownloadFormat
import com.example.download.HlsQualityVariant
import com.example.download.StreamInspectionResult
import com.example.download.StreamInspector
import com.example.ui.viewmodel.LinkInspectionUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewDownloadSheet(
    initialUrl: String = "",
    initialUserAgent: String = StreamInspector.DEFAULT_USER_AGENT,
    initialReferer: String = "",
    initialCookies: String = "",
    inspectionState: LinkInspectionUiState,
    onInspectUrl: (url: String, userAgent: String, referer: String, cookies: String) -> Unit,
    onStartDownload: (StreamInspectionResult, String, HlsQualityVariant?) -> Unit,
    onBatchDownload: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    var mode by remember { mutableIntStateOf(0) } // 0 = Único, 1 = Lote
    var urlText by remember(initialUrl) { mutableStateOf(initialUrl) }
    var batchText by remember { mutableStateOf("") }
    var customTitle by remember { mutableStateOf("") }
    var selectedVariant by remember { mutableStateOf<HlsQualityVariant?>(null) }
    var showAdvanced by remember { mutableStateOf(false) }
    var userAgent by remember(initialUserAgent) { mutableStateOf(initialUserAgent) }
    var referer by remember(initialReferer) { mutableStateOf(initialReferer) }
    var cookies by remember(initialCookies) { mutableStateOf(initialCookies) }

    LaunchedEffect(initialUrl, initialReferer, initialCookies) {
        if (initialUrl.isNotBlank()) {
            onInspectUrl(initialUrl, userAgent, referer, cookies)
        }
    }

    LaunchedEffect(inspectionState) {
        if (inspectionState is LinkInspectionUiState.Ready) {
            customTitle = inspectionState.result.suggestedTitle
            selectedVariant = inspectionState.result.hlsVariants.firstOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Novo Download",
                    style = MaterialTheme.typography.titleLarge
                )
                FormatBadge(format = DownloadFormat.MP4, qualityLabel = "HLS")
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(NineDmIcons.Link, contentDescription = null, modifier = Modifier.size(16.dp)) }
                ) { Text("Link Único") }
                SegmentedButton(
                    selected = mode == 1,
                    onClick = { mode = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(NineDmIcons.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp)) }
                ) { Text("Vários Links") }
            }

            if (mode == 1) {
                OutlinedTextField(
                    value = batchText,
                    onValueChange = { batchText = it },
                    label = { Text("Links (.mp4 ou .m3u8, um por linha)") },
                    minLines = 4,
                    maxLines = 7,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isNotBlank()) batchText = clip
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Icon(NineDmIcons.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Colar")
                    }
                    Button(
                        onClick = {
                            onBatchDownload(batchText)
                            onDismiss()
                        },
                        enabled = batchText.isNotBlank(),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(46.dp)
                    ) {
                        Icon(NineDmIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Baixar Tudo")
                    }
                }
            } else {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("URL (.mp4 / .m3u8)") },
                    leadingIcon = { Icon(NineDmIcons.Link, contentDescription = null) },
                    trailingIcon = {
                        if (urlText.isNotBlank()) {
                            IconButton(onClick = { urlText = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Limpar")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isNotBlank()) urlText = clip
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("paste_clipboard_button")
                    ) {
                        Icon(NineDmIcons.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Colar")
                    }

                    Button(
                        onClick = { onInspectUrl(urlText, userAgent, referer, cookies) },
                        enabled = urlText.isNotBlank() && inspectionState !is LinkInspectionUiState.Loading,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("analyze_link_button")
                    ) {
                        if (inspectionState is LinkInspectionUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Analisar")
                    }
                }

                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.align(Alignment.Start)
                ) {
                    Icon(
                        imageVector = if (showAdvanced) NineDmIcons.ExpandLess else NineDmIcons.ExpandMore,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Cabeçalhos (Referer / User-Agent / Cookie)")
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = referer,
                            onValueChange = { referer = it },
                            label = { Text("Referer") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = userAgent,
                            onValueChange = { userAgent = it },
                            label = { Text("User-Agent") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cookies,
                            onValueChange = { cookies = it },
                            label = { Text("Cookie") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                when (inspectionState) {
                    is LinkInspectionUiState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(NineDmIcons.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Text(inspectionState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }

                    is LinkInspectionUiState.Ready -> {
                        val info = inspectionState.result
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FormatBadge(
                                        format = info.format,
                                        qualityLabel = if (info.contentLength > 0) formatBytes(info.contentLength) else "Stream"
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (info.supportsRange) "Retomável" else "Direto",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = customTitle,
                                    onValueChange = { customTitle = it },
                                    label = { Text("Nome do arquivo") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("download_title_input")
                                )

                                if (info.format == DownloadFormat.HLS_M3U8 && info.hlsVariants.isNotEmpty()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(NineDmIcons.HighQuality, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Qualidades Detectadas (${info.hlsVariants.size})", style = MaterialTheme.typography.labelLarge)
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        info.hlsVariants.forEach { variant ->
                                            val isSelected = selectedVariant?.id == variant.id
                                            Surface(
                                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { selectedVariant = variant }
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    RadioButton(selected = isSelected, onClick = { selectedVariant = variant })
                                                    Text(variant.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        onStartDownload(info, customTitle, selectedVariant)
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("start_download_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(NineDmIcons.Download, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Baixar Agora")
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}
