package com.example

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import com.example.ui.components.NineDmIcons
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.DownloadFormat
import com.example.data.prefs.ThemeMode
import com.example.download.HlsQualityVariant
import com.example.download.StreamInspectionResult
import androidx.compose.ui.res.stringResource
import com.example.ui.components.FormatBadge
import com.example.ui.components.formatBytes
import com.example.ui.theme.NineDmTheme
import kotlinx.coroutines.launch

class QuickDownloadDialogActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val extractedUrl = extractUrlFromIntent(intent)
        if (extractedUrl.isBlank()) {
            Toast.makeText(this, "Nenhum link válido encontrado", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val container = (application as NineDmApplication).container

        setContent {
            val settings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = com.example.data.prefs.AppSettings()
            )
            val scope = rememberCoroutineScope()
            var inspecting by remember { mutableStateOf(true) }
            var inspection by remember { mutableStateOf<StreamInspectionResult?>(null) }
            var errorMsg by remember { mutableStateOf<String?>(null) }
            var customTitle by remember { mutableStateOf("") }
            var selectedVariant by remember { mutableStateOf<HlsQualityVariant?>(null) }

            LaunchedEffect(extractedUrl) {
                inspecting = true
                errorMsg = null
                container.downloadRepository.inspectUrl(extractedUrl)
                    .onSuccess { res ->
                        inspection = res
                        customTitle = res.suggestedTitle
                        selectedVariant = res.hlsVariants.firstOrNull()
                        inspecting = false
                    }
                    .onFailure { err ->
                        errorMsg = err.localizedMessage ?: "Falha ao analisar o link"
                        inspecting = false
                    }
            }

            NineDmTheme(
                darkTheme = settings.themeMode == ThemeMode.DARK,
                accentPreset = settings.accentPreset
            ) {
                FloatingDownloadOverlay(
                    url = extractedUrl,
                    inspecting = inspecting,
                    inspection = inspection,
                    errorMessage = errorMsg,
                    customTitle = customTitle,
                    onTitleChange = { customTitle = it },
                    selectedVariant = selectedVariant,
                    onSelectVariant = { selectedVariant = it },
                    onDownloadInBackground = {
                        val info = inspection ?: return@FloatingDownloadOverlay
                        scope.launch {
                            container.downloadRepository.enqueueDownload(info, customTitle, selectedVariant)
                            Toast.makeText(
                                this@QuickDownloadDialogActivity,
                                "9DM: Baixando em segundo plano",
                                Toast.LENGTH_SHORT
                            ).show()
                            finish()
                        }
                    },
                    onOpenFullApp = {
                        startActivity(
                            Intent(this@QuickDownloadDialogActivity, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                        )
                        finish()
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    private fun extractUrlFromIntent(intent: Intent?): String {
        if (intent == null) return ""
        val raw = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString.orEmpty()
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            else -> intent.dataString.orEmpty()
        }
        val match = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE).find(raw)
        return match?.value?.trim().orEmpty()
    }
}

@Composable
private fun FloatingDownloadOverlay(
    url: String,
    inspecting: Boolean,
    inspection: StreamInspectionResult?,
    errorMessage: String?,
    customTitle: String,
    onTitleChange: (String) -> Unit,
    selectedVariant: HlsQualityVariant?,
    onSelectVariant: (HlsQualityVariant) -> Unit,
    onDownloadInBackground: () -> Unit,
    onOpenFullApp: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            tonalElevation = 10.dp,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "9DM",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Download Rápido",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                    }
                }

                Text(
                    text = url,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (inspecting) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Analisando mídia…", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    OutlinedButton(
                        onClick = onOpenFullApp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(NineDmIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Abrir no 9DM")
                    }
                } else if (inspection != null) {
                    FormatBadge(
                        format = inspection.format,
                        qualityLabel = if (inspection.contentLength > 0) formatBytes(inspection.contentLength) else "Stream"
                    )

                    OutlinedTextField(
                        value = customTitle,
                        onValueChange = onTitleChange,
                        label = { Text("Nome") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (inspection.format == DownloadFormat.HLS_M3U8 && inspection.hlsVariants.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            inspection.hlsVariants.take(4).forEach { variant ->
                                val selected = selectedVariant?.id == variant.id
                                Surface(
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectVariant(variant) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(selected = selected, onClick = { onSelectVariant(variant) })
                                        Text(
                                            text = variant.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenFullApp,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(NineDmIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Abrir App")
                        }
                        Button(
                            onClick = onDownloadInBackground,
                            modifier = Modifier
                                .weight(1.3f)
                                .height(46.dp)
                        ) {
                            Icon(NineDmIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Baixar")
                        }
                    }
                    Text(
                        text = stringResource(R.string.made_by_boy_feljo),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        }
    }
}
