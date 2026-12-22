package dev.jianpan.ui

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.jianpan.ActionButton
import dev.jianpan.CloudApp
import dev.jianpan.CloudBg
import dev.jianpan.CloudBlue
import dev.jianpan.CloudCard
import dev.jianpan.CloudColors
import dev.jianpan.CloudIcon
import dev.jianpan.CloudIconBadge
import dev.jianpan.CloudMuted
import dev.jianpan.CloudRadius
import dev.jianpan.CloudSpacing
import dev.jianpan.CloudTextField
import dev.jianpan.CloudTheme
import dev.jianpan.CloudType
import dev.jianpan.applyCloudWindowTheme
import dev.jianpan.cloudScrollPhysics
import dev.jianpan.cloudSquircle
import dev.jianpan.core.LoginBackupCodec
import dev.jianpan.enableCloudEdgeToEdge
import dev.jianpan.loadingPulse
import dev.jianpan.rememberMiuixBackdrop
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

class LoginBackupModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CloudApp
    var exportPassword by mutableStateOf("")
    var confirmation by mutableStateOf("")
    var importPassword by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set

    var message by mutableStateOf("")
        private set

    var error by mutableStateOf("")
        private set

    var exportRequest by mutableIntStateOf(0)
        private set

    var exportLaunchedFor = 0
    private var pendingExport: ByteArray? = null
    private var exportCount = 0
    private var pendingImportPassword: CharArray? = null

    fun prepareExport() {
        if (busy) return
        val password = exportPassword.toCharArray()
        try {
            LoginBackupCodec.validatePassword(password)
            require(exportPassword == confirmation) { "两次输入的导出密码不一致" }
        } catch (e: IllegalArgumentException) {
            password.fill('\u0000')
            error = e.message.orEmpty()
            return
        }
        busy = true
        error = ""
        message = "正在加密登录信息…"
        exportPassword = ""
        confirmation = ""
        viewModelScope.launch {
            try {
                val accounts = app.loginBackups.snapshot()
                val encoded = withContext(Dispatchers.IO) { LoginBackupCodec.encrypt(accounts, password) }
                pendingExport = encoded
                exportCount = accounts.size
                message = "请选择备份保存位置"
                exportRequest++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e, "无法加密导出登录信息")
                busy = false
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun exportResult(uri: Uri?) {
        val encoded = pendingExport
        pendingExport = null
        if (uri == null) {
            encoded?.fill(0)
            message = "已取消导出"
            busy = false
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                require(encoded != null) { "导出已中断，请重新导出" }
                withContext(Dispatchers.IO) {
                    val output = app.contentResolver.openOutputStream(uri, "wt") ?: error("无法打开保存位置")
                    output.use {
                        it.write(encoded)
                        it.flush()
                    }
                    val saved = app.contentResolver.openInputStream(uri)?.use(LoginBackupCodec::readFile)
                        ?: error("无法核对已保存的备份")
                    require(
                        MessageDigest.isEqual(
                            MessageDigest.getInstance("SHA-256").digest(encoded),
                            MessageDigest.getInstance("SHA-256").digest(saved),
                        ),
                    ) {
                        "备份保存校验失败，请重新导出"
                    }
                }
                message = "已加密导出 $exportCount 个账号"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) {
                    runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
                }
                failure(e, "无法保存登录备份，请重新选择位置")
            } finally {
                encoded?.fill(0)
                busy = false
            }
        }
    }

    fun beginImport(): Boolean {
        if (busy) return false
        val password = importPassword.toCharArray()
        try {
            LoginBackupCodec.validatePassword(password)
        } catch (e: IllegalArgumentException) {
            password.fill('\u0000')
            error = e.message.orEmpty()
            return false
        }
        pendingImportPassword = password
        importPassword = ""
        error = ""
        message = "请选择登录备份文件"
        busy = true
        return true
    }

    fun importResult(uri: Uri?) {
        val password = pendingImportPassword
        pendingImportPassword = null
        if (uri == null) {
            password?.fill('\u0000')
            busy = false
            message = "已取消导入"
            return
        }
        busy = true
        message = "正在解密并验证登录信息…"
        viewModelScope.launch {
            try {
                require(password != null) { "导入已中断，请重新输入备份密码" }
                val accounts = withContext(Dispatchers.IO) {
                    val encoded = app.contentResolver.openInputStream(uri)?.use(LoginBackupCodec::readFile)
                        ?: error("无法读取备份文件")
                    LoginBackupCodec.decrypt(encoded, password)
                }
                val result = app.loginBackups.restore(accounts)
                message = "已导入 ${result.added} 个账号，跳过 ${result.skipped} 个已有账号。可在“账号与网盘”中切换。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e, "无法导入登录备份")
            } finally {
                password?.fill('\u0000')
                busy = false
            }
        }
    }

    private fun failure(e: Exception, fallback: String) {
        message = ""
        error = if (e is IllegalArgumentException) e.message ?: fallback else fallback
    }

    override fun onCleared() {
        exportPassword = ""
        confirmation = ""
        importPassword = ""
        pendingExport?.fill(0)
        pendingImportPassword?.fill('\u0000')
        super.onCleared()
    }
}

class LoginBackupActivity : ComponentActivity() {
    private val model: LoginBackupModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        applyCloudWindowTheme()
        super.onCreate(savedInstanceState)
        enableCloudEdgeToEdge()
        setContent {
            CloudTheme {
                val exporter = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("application/octet-stream"),
                    model::exportResult,
                )
                val importer = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument(),
                    model::importResult,
                )
                LaunchedEffect(model.exportRequest) {
                    if (model.exportRequest > model.exportLaunchedFor) {
                        model.exportLaunchedFor = model.exportRequest
                        val date = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                        try {
                            exporter.launch("简盘登录备份-$date.jplogin")
                        } catch (_: Exception) {
                            model.exportResult(null)
                        }
                    }
                }
                BackHandler(model.busy) {}
                val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
                val backdrop = rememberMiuixBackdrop()
                val surfaceColor = CloudBg
                val bandBrush = remember(surfaceColor) { GlassTopAppBarDefaults.bandBrush(surfaceColor) }
                Scaffold(
                    containerColor = CloudBg,
                    topBar = {
                        GlassTopAppBar(
                            title = "登录信息备份",
                            largeTitle = "登录信息备份",
                            expandable = true,
                            progressiveBlur = backdrop != null,
                            backdrop = backdrop,
                            scrollBehavior = scrollBehavior,
                            bandBrush = bandBrush,
                            navigationIcon = {
                                GlassIconButton(
                                    onClick = { if (!model.busy) finish() },
                                    modifier = Modifier.semantics { contentDescription = "返回设置" },
                                ) {
                                    CloudIcon("back", CloudColors.primary, CloudSpacing.icon)
                                }
                            },
                        )
                    },
                ) { padding ->
                    Box(
                        Modifier.fillMaxSize()
                            .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                            .background(CloudBg)
                            .loadingPulse(model.busy),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            Modifier.widthIn(max = CloudSpacing.contentWidth)
                                .fillMaxSize()
                                .imePadding()
                                .cloudScrollPhysics(scrollBehavior)
                                .verticalScroll(rememberScrollState())
                                .padding(padding)
                                .padding(CloudSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(CloudSpacing.lg),
                        ) {
                            BackupCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                                ) {
                                    CloudIconBadge(
                                        "lock",
                                        CloudBlue,
                                        MiuixTheme.colorScheme.primaryContainer,
                                        boxSize = CloudSpacing.handle,
                                        iconSize = CloudSpacing.smallIcon,
                                        cornerRadius = CloudRadius.sm,
                                    )
                                    Text("加密导出", style = CloudType.titleMedium, color = CloudColors.primary)
                                }
                                Text(
                                    "备份本机已登录的百度和 115 账号，保存到你选择的位置。",
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                )
                                BackupPassword("导出密码", model.exportPassword, !model.busy) {
                                    model.exportPassword = it
                                }
                                BackupPassword("确认导出密码", model.confirmation, !model.busy) {
                                    model.confirmation = it
                                }
                                ActionButton(
                                    busy = model.busy,
                                    onClick = model::prepareExport,
                                    enabled = !model.busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CloudSpacing.touch),
                                ) {
                                    Text("选择位置并加密导出")
                                }
                            }
                            BackupCard {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(CloudSpacing.insetSmall),
                                ) {
                                    CloudIconBadge(
                                        "download",
                                        CloudColors.image,
                                        CloudColors.imageContainer,
                                        boxSize = CloudSpacing.handle,
                                        iconSize = CloudSpacing.smallIcon,
                                        cornerRadius = CloudRadius.sm,
                                    )
                                    Text("加密导入", style = CloudType.titleMedium, color = CloudColors.primary)
                                }
                                Text(
                                    "输入备份密码后选择文件。添加备份中的账号，已有账号会保留并跳过。",
                                    style = CloudType.bodySmall,
                                    color = CloudMuted,
                                )
                                BackupPassword("导入密码", model.importPassword, !model.busy) {
                                    model.importPassword = it
                                }
                                ActionButton(
                                    busy = model.busy,
                                    onClick = {
                                        if (model.beginImport()) {
                                            try {
                                                importer.launch(arrayOf("*/*"))
                                            } catch (_: Exception) {
                                                model.importResult(null)
                                            }
                                        }
                                    },
                                    enabled = !model.busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = CloudSpacing.touch),
                                ) {
                                    Text("选择备份并导入")
                                }
                            }
                            Text(
                                "密码至少 8 位，请妥善保存。备份密码无法找回，文件不包含网盘文件或下载内容。",
                                color = CloudMuted,
                                style = CloudType.bodySmall,
                            )
                            if (model.error.isNotBlank()) {
                                Text(
                                    model.error,
                                    color = CloudColors.danger,
                                    style = CloudType.bodySmall,
                                    modifier = Modifier.fillMaxWidth()
                                        .cloudSquircle(CloudColors.dangerContainer, CloudRadius.md)
                                        .padding(CloudSpacing.md),
                                )
                            }
                            if (model.message.isNotBlank()) {
                                Text(
                                    model.message,
                                    color = CloudColors.success,
                                    style = CloudType.bodySmall,
                                    modifier = Modifier.fillMaxWidth()
                                        .cloudSquircle(CloudColors.successContainer, CloudRadius.md)
                                        .padding(CloudSpacing.md),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupCard(content: @Composable ColumnScope.() -> Unit) {
    CloudCard(cornerRadius = CloudRadius.lg, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(CloudSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(CloudSpacing.md),
            content = content,
        )
    }
}

@Composable
private fun BackupPassword(
    label: String,
    value: String,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    CloudTextField(
        value = value,
        onValueChange = change,
        enabled = enabled,
        singleLine = true,
        label = { Text(label, style = CloudType.bodySmall) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
    )
}
