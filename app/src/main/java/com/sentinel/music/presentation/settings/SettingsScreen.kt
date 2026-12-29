package com.sentinel.music.presentation.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.music.data.session.SessionManager
import com.sentinel.music.data.update.AppUpdateHelper
import com.sentinel.music.presentation.main.MainUiState
import com.sentinel.music.presentation.main.MainViewModel
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    sessionManager: SessionManager,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showClearOfflineDialog by remember { mutableStateOf(false) }
    var showClearStreamDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDuplicatesDialog by remember { mutableStateOf(false) }
    var isLoadingDuplicates by remember { mutableStateOf(false) }
    var duplicateGroups by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var duplicatesStatus by remember { mutableStateOf<String?>(null) }
    var isUploadingAudio by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf<String?>(null) }

    val audioPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isUploadingAudio = true
            uploadStatus = "Загрузка файла на сервер..."
            viewModel.uploadTrackUri(uri) { ok, msg ->
                isUploadingAudio = false
                uploadStatus = msg
                android.widget.Toast.makeText(context, msg ?: if (ok) "Готово" else "Ошибка", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    val currentAppVersion = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.6"
    }
    val appUpdate = state.appUpdate

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
        viewModel.checkForAppUpdates(force = false)
    }

    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val selectedThemeId by sessionManager.uiThemeFlow.collectAsState()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ====================================================================
        // 1. ПРОФИЛЬ И СЕРВЕР
        // ====================================================================
        item {
            AccountCard(
                username = state.currentUsername.ifEmpty { sessionManager.username ?: "Пользователь" },
                serverUrl = sessionManager.serverUrl,
                isAdmin = state.isCurrentUserAdmin || sessionManager.isAdmin,
                onLogoutClick = { showLogoutDialog = true }
            )
        }

        // ====================================================================
        // 1.5. ОФОРМЛЕНИЕ И ТЕМА (ОБСИДИАНОВОЕ СТЕКЛО + 4 ТЕМЫ ВЕБ-ПАНЕЛИ)
        // ====================================================================
        item {
            Text(
                text = "Оформление интерфейса",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        item {
            ThemeSelectorCard(
                selectedThemeId = selectedThemeId,
                onSelectTheme = { theme -> sessionManager.uiThemeId = theme.id }
            )
        }

        // ====================================================================
        // 2. ПОЛНОЕ СКАЧИВАНИЕ ФОНОТЕКИ В КЕШ
        // ====================================================================
        item {
            FullDownloadCard(
                state = state,
                onStartFullDownload = { viewModel.startFullDownload(onlyLiked = false) },
                onStartLikedDownload = { viewModel.startFullDownload(onlyLiked = true) },
                onCancelDownload = { viewModel.cancelFullDownload() }
            )
        }

        // ====================================================================
        // 3. НАСТРОЙКИ КЕШИРОВАНИЯ И СЕТИ
        // ====================================================================
        item {
            Text(
                text = "Кеширование и сеть",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.bgCard,
                border = BorderStroke(1.dp, colors.borderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Оффлайн-режим (автоматическое сохранение в кеш)
                    SettingsSwitchRow(
                        title = "Оффлайн-режим (сохранение в кеш)",
                        subtitle = "Воспроизводимые треки автоматически сохраняются на устройство для прослушивания без интернета",
                        icon = Icons.Filled.CloudDownload,
                        checked = state.isDownloadMode,
                        onCheckedChange = { viewModel.toggleDownloadMode() }
                    )

                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(vertical = 12.dp))

                    // Предзагрузка следующего трека
                    SettingsSwitchRow(
                        title = "Предзагрузка следующего трека",
                        subtitle = "Заранее кешировать следующий трек в очереди для моментального перехода",
                        icon = Icons.Filled.FastForward,
                        checked = state.preloadNextTrack,
                        onCheckedChange = { viewModel.setPreloadNextTrack(it) }
                    )

                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(vertical = 12.dp))

                    // Только по Wi-Fi
                    SettingsSwitchRow(
                        title = "Скачивать только по Wi-Fi",
                        subtitle = "Запрещает скачивание треков и фонотеки при использовании мобильного интернета",
                        icon = Icons.Filled.Wifi,
                        checked = state.downloadOnlyOnWifi,
                        onCheckedChange = { viewModel.setDownloadOnlyOnWifi(it) }
                    )

                    HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(vertical = 12.dp))

                    // Лимит кеша потока
                    Text(
                        text = "Лимит кеша потокового плеера (LRU)",
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Автоматическая очистка старых треков при превышении лимита",
                        color = colors.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                    )

                    val cacheSizeOptions = listOf(250, 500, 1000, 2000, 5000)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        cacheSizeOptions.forEach { sizeMb ->
                            val isSelected = state.maxStreamCacheSizeMb == sizeMb
                            val label = if (sizeMb >= 1000) "${sizeMb / 1000} ГБ" else "$sizeMb МБ"

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) colors.primary else colors.bgWell,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) colors.borderHighlight else colors.borderColor
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { viewModel.setStreamCacheSizeMb(sizeMb) }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) colors.textOnAccent else colors.textSecondary,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // ====================================================================
        // 4. ХРАНИЛИЩЕ И ОЧИСТКА
        // ====================================================================
        item {
            Text(
                text = "Хранилище устройства",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        item {
            StorageStatsCard(
                offlineBytes = state.offlineTracksSizeBytes,
                streamCacheBytes = state.streamCacheSizeBytes,
                downloadedCount = state.downloadedTrackIds.size,
                onClearOffline = { showClearOfflineDialog = true },
                onClearStream = { showClearStreamDialog = true }
            )
        }

        // ====================================================================
        // 5. ЗВУК И ВОСПРОИЗВЕДЕНИЕ
        // ====================================================================
        item {
            Text(
                text = "Звук и воспроизведение",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.bgCard,
                border = BorderStroke(1.dp, colors.borderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsSwitchRow(
                        title = "Нормализация громкости (EBU R128)",
                        subtitle = "Выравнивание громкости треков без перегрузок и искажений",
                        icon = Icons.Filled.GraphicEq,
                        checked = state.isLoudnessNormalizationEnabled,
                        onCheckedChange = { viewModel.setLoudnessNormalization(it) }
                    )

                    AnimatedVisibility(visible = state.isLoudnessNormalizationEnabled) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            Text(
                                text = "Целевой уровень: ${state.loudnessTargetLufs.toInt()} LUFS",
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Slider(
                                value = state.loudnessTargetLufs,
                                onValueChange = { viewModel.setLoudnessTarget(it) },
                                valueRange = -23.0f..-11.0f,
                                steps = 11,
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.primarySoft,
                                    activeTrackColor = colors.primary,
                                    inactiveTrackColor = colors.bgWell
                                )
                            )
                        }
                    }
                }
            }
        }

        // ====================================================================
        // 6. SENTINEL CONNECT (УПРАВЛЕНИЕ ПК)
        // ====================================================================
        item {
            Text(
                text = "Sentinel Connect (Управление ПК)",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.bgCard,
                border = BorderStroke(1.dp, colors.borderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsSwitchRow(
                        title = "Бесшовный переход с ПК (Handoff)",
                        subtitle = "При выключении компьютера продолжать прослушивание на телефоне с сохранением трека, позиции и очереди",
                        icon = Icons.Filled.Computer,
                        checked = state.isPcPlaybackHandoffEnabled,
                        onCheckedChange = { viewModel.setPcPlaybackHandoffEnabled(it) }
                    )
                }
            }
        }

        val isAdminUser = state.isCurrentUserAdmin || sessionManager.isAdmin
        if (isAdminUser) {
            item {
                Text(
                    text = "Инструменты администратора",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.bgCard,
                    border = BorderStroke(1.dp, colors.borderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (!isUploadingAudio) {
                                    audioPickerLauncher.launch(arrayOf("audio/*"))
                                }
                            },
                            enabled = !isUploadingAudio,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.textOnAccent
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, tint = colors.textOnAccent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isUploadingAudio) "Загрузка..." else "Загрузить аудио на сервер",
                                color = colors.textOnAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (uploadStatus != null) {
                            Text(text = uploadStatus ?: "", fontSize = 12.sp, color = colors.textSecondary)
                        }

                        OutlinedButton(
                            onClick = {
                                showDuplicatesDialog = true
                                isLoadingDuplicates = true
                                duplicatesStatus = null
                                viewModel.fetchDuplicates { groups, err ->
                                    isLoadingDuplicates = false
                                    duplicateGroups = groups
                                    duplicatesStatus = err
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primarySoft),
                            border = BorderStroke(1.dp, colors.borderColor)
                        ) {
                            Icon(Icons.Filled.FindInPage, contentDescription = null, tint = colors.primarySoft, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Проверить дубликаты фонотеки", color = colors.primarySoft)
                        }
                    }
                }
            }
        }

        // ====================================================================
        // 7. О ПРИЛОЖЕНИИ И ОБНОВЛЕНИЯ С GITHUB
        // ====================================================================
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.bgCard,
                border = BorderStroke(
                    1.dp,
                    if (appUpdate.availableVersion != null) colors.accentCyan else colors.borderColor
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Sentinel Music",
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Версия $currentAppVersion • Поддержка FLAC Lossless и Офлайн-кеша",
                        color = colors.textMuted,
                        fontSize = 12.sp
                    )

                    Spacer(Modifier.height(10.dp))

                    val availableVersion = appUpdate.availableVersion
                    if (availableVersion != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.accentGreen.copy(alpha = 0.16f),
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Text(
                                text = "Доступно обновление: v$availableVersion!",
                                color = colors.accentGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        if (appUpdate.isDownloading) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                LinearProgressIndicator(
                                    progress = { appUpdate.downloadProgress },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                    color = colors.accentCyan,
                                    trackColor = colors.bgWell
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = appUpdate.downloadStatusText ?: "Загрузка обновления...",
                                    color = colors.textMuted,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            val statusText = appUpdate.downloadStatusText
                            if (!statusText.isNullOrBlank()) {
                                Text(
                                    text = statusText,
                                    color = colors.accentRose,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val canInstallApk = !appUpdate.downloadUrl.isNullOrBlank() &&
                                    !appUpdate.expectedSha256.isNullOrBlank()
                                if (canInstallApk) {
                                    Button(
                                        onClick = { viewModel.startInAppUpdate(context) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.accentCyan,
                                            contentColor = colors.textOnAccent
                                        ),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null,
                                            tint = colors.textOnAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Установить обновление",
                                            color = colors.textOnAccent,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                val pageUrl = appUpdate.releasePageUrl ?: AppUpdateHelper.GITHUB_RELEASES_PAGE_URL
                                TextButton(
                                    onClick = {
                                        if (AppUpdateHelper.isTrustedGithubUrl(pageUrl)) {
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(pageUrl))
                                            context.startActivity(intent)
                                        }
                                    }
                                ) {
                                    Text(
                                        text = "GitHub",
                                        color = colors.primarySoft,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    } else {
                        val checkMsg = appUpdate.checkMessage
                        if (!checkMsg.isNullOrBlank()) {
                            Text(
                                text = checkMsg,
                                color = colors.textMuted,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                        }

                        TextButton(
                            onClick = { viewModel.checkForAppUpdates(force = true) },
                            enabled = !appUpdate.isChecking
                        ) {
                            Text(
                                text = if (appUpdate.isChecking) "Проверка..." else "Проверить обновления",
                                color = colors.primarySoft,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // ====================================================================
        // 8. ВЫХОД ИЗ АККАУНТА
        // ====================================================================
        item {
            OutlinedButton(
                onClick = { showLogoutDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = colors.accentRose
                ),
                border = BorderStroke(1.dp, colors.accentRose.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.accentRose
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Выйти из аккаунта",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accentRose
                )
            }
        }
    }

    // Диалог подтверждения очистки офлайн-треков
    if (showDuplicatesDialog) {
        AlertDialog(
            onDismissRequest = { showDuplicatesDialog = false },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Дубликаты фонотеки") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (isLoadingDuplicates) {
                        Box(modifier = Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = colors.primary)
                        }
                    } else if (duplicatesStatus != null) {
                        Text(duplicatesStatus ?: "", color = colors.accentRose)
                    } else if (duplicateGroups.isEmpty()) {
                        Text("Дубликатов треков не обнаружено.", color = colors.textSecondary)
                    } else {
                        Text("Найдено групп дубликатов: ${duplicateGroups.size}", color = colors.textSecondary, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        val redundantIds = duplicateGroups.flatMap { grp ->
                            @Suppress("UNCHECKED_CAST")
                            val items = grp["tracks"] as? List<Map<String, Any?>> ?: emptyList()
                            items.drop(1).mapNotNull { (it["id"] as? Number)?.toInt() }
                        }
                        Text(
                            "Лишних копий (помимо лучшего качества): ${redundantIds.size}",
                            color = colors.accentAmber,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                val redundantIds = duplicateGroups.flatMap { grp ->
                    @Suppress("UNCHECKED_CAST")
                    val items = grp["tracks"] as? List<Map<String, Any?>> ?: emptyList()
                    items.drop(1).mapNotNull { (it["id"] as? Number)?.toInt() }
                }
                if (redundantIds.isNotEmpty() && !isLoadingDuplicates) {
                    Button(
                        onClick = {
                            isLoadingDuplicates = true
                            viewModel.deleteDuplicateTrackIds(redundantIds) { ok, msg ->
                                isLoadingDuplicates = false
                                showDuplicatesDialog = false
                                android.widget.Toast.makeText(context, msg ?: if (ok) "Удалено" else "Ошибка", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentRose,
                            contentColor = colors.textOnAccent
                        )
                    ) {
                        Text("Удалить лишние")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDuplicatesDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textMuted)
                ) {
                    Text("Закрыть")
                }
            }
        )
    }

    if (showClearOfflineDialog) {
        AlertDialog(
            onDismissRequest = { showClearOfflineDialog = false },
            title = { Text("Очистить скачанные треки?") },
            text = {
                Text(
                    "Будут удалены все ${state.downloadedTrackIds.size} сохраненных треков " +
                    "(${formatBytes(state.offlineTracksSizeBytes)}). " +
                    "Вы сможете скачать их снова в любое время."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearOfflineCache()
                        showClearOfflineDialog = false
                    }
                ) {
                    Text("Удалить все", color = colors.accentRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearOfflineDialog = false }) {
                    Text("Отмена", color = colors.textMuted)
                }
            },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary
        )
    }

    // Диалог подтверждения очистки потокового кеша
    if (showClearStreamDialog) {
        AlertDialog(
            onDismissRequest = { showClearStreamDialog = false },
            title = { Text("Очистить кеш потока?") },
            text = { Text("Будет очищен временный буфер потокового плеера (${formatBytes(state.streamCacheSizeBytes)}).") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearStreamCache()
                        showClearStreamDialog = false
                    }
                ) {
                    Text("Очистить", color = colors.primarySoft)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearStreamDialog = false }) {
                    Text("Отмена", color = colors.textMuted)
                }
            },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary
        )
    }

    // Диалог подтверждения выхода
    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("Вы выйдете из профиля '${sessionManager.username}'. Локально сохраненные треки не будут удалены.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        onLogout()
                    }
                ) {
                    Text("Выйти", color = colors.accentRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Отмена", color = colors.textMuted)
                }
            },
            containerColor = colors.bgModal,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary
        )
    }
}

// ============================================================================
// ВСПОМОГАТЕЛЬНЫЕ КОМПОНЕНТЫ
// ============================================================================

@Composable
private fun ThemeSelectorCard(
    selectedThemeId: String,
    onSelectTheme: (com.sentinel.music.ui.theme.SentinelThemeId) -> Unit
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val themes = com.sentinel.music.ui.theme.SentinelThemeId.entries

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bgCard,
        border = BorderStroke(1.dp, colors.borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            themes.chunked(2).forEach { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowThemes.forEach { theme ->
                        ThemePresetTile(
                            theme = theme,
                            isSelected = selectedThemeId == theme.id,
                            onClick = { onSelectTheme(theme) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePresetTile(
    theme: com.sentinel.music.ui.theme.SentinelThemeId,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) colors.primaryTint else colors.bgWell,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) colors.borderHighlight else colors.borderSubtle
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(theme.swatchBg, theme.swatchPrimary, theme.swatchAccent).forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(swatch)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isSelected) colors.primary else colors.bgSubtle
                ) {
                    Text(
                        text = theme.badge,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) colors.textOnAccent else colors.textMuted,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = theme.displayName,
                color = if (isSelected) colors.primarySoft else colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = theme.description,
                color = colors.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AccountCard(
    username: String,
    serverUrl: String,
    isAdmin: Boolean,
    onLogoutClick: () -> Unit
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bgCard,
        border = BorderStroke(1.dp, colors.borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = username.take(1).uppercase(),
                    color = colors.textOnAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = username,
                        color = colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isAdmin) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = colors.accentAmber.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "ADMIN",
                                color = colors.accentAmber,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = serverUrl,
                    color = colors.textMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onLogoutClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = "Выйти",
                    tint = colors.accentRose
                )
            }
        }
    }
}

@Composable
private fun FullDownloadCard(
    state: MainUiState,
    onStartFullDownload: () -> Unit,
    onStartLikedDownload: () -> Unit,
    onCancelDownload: () -> Unit
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val totalTracks = maxOf(state.totalServerTracksCount, state.tracks.size)
    val downloadedCount = state.downloadedTrackIds.size

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bgCard,
        border = BorderStroke(1.dp, colors.borderHighlight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primaryTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDownload,
                        contentDescription = null,
                        tint = colors.primarySoft,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Полное скачивание в кеш",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "В кеше: $downloadedCount из $totalTracks треков",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (state.isFullDownloading) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Скачивание: ${state.fullDownloadCurrentIndex} из ${state.fullDownloadTotal}",
                            color = colors.primarySoft,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${(state.fullDownloadProgress * 100).toInt()}%",
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    LinearProgressIndicator(
                        progress = { state.fullDownloadProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = colors.accentGreen,
                        trackColor = colors.bgWell
                    )

                    if (state.fullDownloadCurrentTrackName.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.fullDownloadCurrentTrackName,
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Успешно: ${state.fullDownloadCompletedCount} • Ошибок: ${state.fullDownloadFailedCount}",
                        color = colors.textMuted,
                        fontSize = 11.sp
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentRose),
                        border = BorderStroke(1.dp, colors.accentRose)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Остановить скачивание")
                    }
                }
            } else {
                Text(
                    text = "Загрузите всю вашу музыкальную библиотеку на телефон, чтобы слушать музыку в самолете, поездках и без доступа к сети.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = onStartFullDownload,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.textOnAccent
                    )
                ) {
                    Icon(Icons.Filled.DownloadForOffline, contentDescription = null, tint = colors.textOnAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("Скачать все треки медиатеки", fontWeight = FontWeight.Bold, color = colors.textOnAccent)
                }

                Spacer(Modifier.height(8.dp))

                OutlinedButton(
                    onClick = onStartLikedDownload,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primarySoft),
                    border = BorderStroke(1.dp, colors.borderHighlight)
                ) {
                    Icon(Icons.Filled.Favorite, contentDescription = null, tint = colors.accentLike, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Скачать только 'Любимые'")
                }
            }
        }
    }
}

@Composable
private fun StorageStatsCard(
    offlineBytes: Long,
    streamCacheBytes: Long,
    downloadedCount: Int,
    onClearOffline: () -> Unit,
    onClearStream: () -> Unit
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors
    val totalBytes = offlineBytes + streamCacheBytes

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.bgCard,
        border = BorderStroke(1.dp, colors.borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Всего занято кешем:", color = colors.textSecondary, fontSize = 14.sp)
                Text(
                    text = formatBytes(totalBytes),
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Офлайн-треки ($downloadedCount)", color = colors.textMuted, fontSize = 12.sp)
                    Text(formatBytes(offlineBytes), color = colors.accentGreen, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Кеш потока", color = colors.textMuted, fontSize = 12.sp)
                    Text(formatBytes(streamCacheBytes), color = colors.primarySoft, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(color = colors.borderSubtle, modifier = Modifier.padding(vertical = 12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onClearStream,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textSecondary),
                    border = BorderStroke(1.dp, colors.borderColor)
                ) {
                    Text("Сброс потока", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = onClearOffline,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accentRose),
                    border = BorderStroke(1.dp, colors.accentRose.copy(alpha = 0.4f))
                ) {
                    Text("Удалить треки", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = com.sentinel.music.ui.theme.SentinelTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) colors.accentGreen else colors.textMuted,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = colors.textMuted,
                lineHeight = 16.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.textOnAccent,
                checkedTrackColor = colors.accentGreen,
                uncheckedThumbColor = colors.textMuted,
                uncheckedTrackColor = colors.bgWell
            )
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 Б"
    val units = arrayOf("Б", "КБ", "МБ", "ГБ")
    var b = bytes.toDouble()
    var u = 0
    while (b >= 1024.0 && u < units.size - 1) {
        b /= 1024.0
        u++
    }
    return String.format(Locale.US, "%.1f %s", b, units[u])
}
