package com.example.reartouchpad

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.reartouchpad.data.TouchpadEventBus
import com.example.reartouchpad.data.TouchpadRepository
import com.example.reartouchpad.rear.RearTouchpadService
import com.example.reartouchpad.shizuku.ShizukuManager
import com.example.reartouchpad.injector.RearAccessibilityService
import com.example.reartouchpad.ui.theme.RearTouchpadTheme
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TouchpadRepository.init(this)
        ShizukuManager.init(this)
        if (TouchpadRepository.configFlow.value.isMasterEnabled) {
            startForegroundService(Intent(this, RearTouchpadService::class.java))
        }
        setContent {
            RearTouchpadTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (TouchpadRepository.configFlow.value.isMasterEnabled &&
            !TouchpadEventBus.runtimeState.value.isServiceRunning
        ) {
            startForegroundService(Intent(this, RearTouchpadService::class.java))
        }
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by TouchpadRepository.configFlow.collectAsState()
    val runtimeState by TouchpadEventBus.runtimeState.collectAsState()
    val shizukuAlive by ShizukuManager.isBinderAlive.collectAsState()
    val shizukuGranted by ShizukuManager.hasPermission.collectAsState()

    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotification by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotification = granted }

    val wallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val destFile = File(context.filesDir, "rear_wallpaper_${System.currentTimeMillis()}.jpg")
                context.filesDir.listFiles { f -> f.name.startsWith("rear_wallpaper_") }?.forEach { it.delete() }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                }
                TouchpadRepository.updateConfig { it.copy(wallpaperPath = destFile.absolutePath) }
                Toast.makeText(context, "背屏壁纸已更新", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "加载壁纸失败: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "RearTouchpad 背屏触控板",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        // 卡片1：全权接管总开关
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("全权接管背屏", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text(
                            text = if (config.isMasterEnabled) "已开启" else "已关闭",
                            color = if (config.isMasterEnabled) Color(0xFF2E7D32) else Color.Gray,
                            fontSize = 13.sp
                        )
                    }
                    Switch(
                        checked = config.isMasterEnabled,
                        onCheckedChange = { enabled ->
                            hasOverlay = Settings.canDrawOverlays(context)
                            if (enabled && !hasOverlay) {
                                Toast.makeText(context, "请先授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                                return@Switch
                            }
                            TouchpadRepository.updateConfig { it.copy(isMasterEnabled = enabled) }
                            val intent = Intent(context, RearTouchpadService::class.java)
                            if (enabled) {
                                context.startForegroundService(intent)
                            } else {
                                RearAccessibilityService.instance?.detachWallpaperOverlay()
                                context.stopService(intent)
                            }
                        }
                    )
                }
                HorizontalDivider()
                Text("服务状态: ${if (runtimeState.isServiceRunning) "运行中" else "未运行"}", fontSize = 13.sp)
                Text("背屏覆盖层: ${if (runtimeState.isOverlayAttached) "已挂载" else "未挂载"}", fontSize = 13.sp)
                Text("背屏分辨率: ${runtimeState.rearDisplayResolution}", fontSize = 13.sp)
            }
        }

        // 卡片2：权限自检
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("权限自检", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

                PermissionRow(
                    title = "悬浮窗权限",
                    granted = hasOverlay,
                    buttonText = "去授权",
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }
                )

                PermissionRow(
                    title = "通知权限 (前台保活)",
                    granted = hasNotification,
                    buttonText = "授权",
                    onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                )

                PermissionRow(
                    title = "Shizuku (${if (shizukuAlive) "在线" else "未运行"})",
                    granted = shizukuGranted,
                    buttonText = "请求授权",
                    onClick = { ShizukuManager.requestPermission() }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("无障碍服务", fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val res = ShizukuManager.enableAccessibilityViaShizuku(context)
                                val msg = if (res.isSuccess) "Shizuku 已开启无障碍" else "失败: ${res.exceptionOrNull()?.message}"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text("Shizuku开启", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) {
                            Text("系统设置", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 卡片3：交互参数调优
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("交互参数调优", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

                Text("防误触死区: ${config.deadzoneDp.toInt()} dp", fontSize = 13.sp)
                Slider(
                    value = config.deadzoneDp,
                    onValueChange = { v -> TouchpadRepository.updateConfig { it.copy(deadzoneDp = v) } },
                    valueRange = 10f..80f
                )

                Text("跟手灵敏度倍率: ${String.format("%.1f", config.touchSensitivity)}x", fontSize = 13.sp)
                Slider(
                    value = config.touchSensitivity,
                    onValueChange = { v -> TouchpadRepository.updateConfig { it.copy(touchSensitivity = v) } },
                    valueRange = 0.8f..3.5f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (config.wallpaperPath.isBlank()) "背屏壁纸: 纯黑节能" else "背屏壁纸: 已自定义",
                        fontSize = 14.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { wallpaperPicker.launch("image/*") }) {
                            Text("选壁纸", fontSize = 12.sp)
                        }
                        if (config.wallpaperPath.isNotBlank()) {
                            OutlinedButton(onClick = {
                                TouchpadRepository.updateConfig { it.copy(wallpaperPath = "") }
                                Toast.makeText(context, "已恢复纯黑背景", Toast.LENGTH_SHORT).show()
                            }) {
                                Text("恢复纯黑", fontSize = 12.sp)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("左右手势镜像", fontSize = 14.sp)
                    Switch(
                        checked = config.invertHorizontalAxis,
                        onCheckedChange = { checked ->
                            TouchpadRepository.updateConfig { it.copy(invertHorizontalAxis = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("仅白名单应用自动接管 (抖音)", fontSize = 14.sp)
                    Switch(
                        checked = config.whitelistModeEnabled,
                        onCheckedChange = { checked ->
                            TouchpadRepository.updateConfig { it.copy(whitelistModeEnabled = checked) }
                        }
                    )
                }
            }
        }

        // 卡片4：实时手势日志
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("实时手势日志", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if (runtimeState.recentLogs.isEmpty()) {
                    Text("暂无日志", fontSize = 12.sp, color = Color.Gray)
                } else {
                    runtimeState.recentLogs.take(10).forEach { log ->
                        Text(log, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    buttonText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (granted) "●" else "●",
                color = if (granted) Color(0xFF2E7D32) else Color(0xFFC62828),
                fontSize = 14.sp
            )
            Text(title, fontSize = 14.sp)
        }
        if (!granted) {
            OutlinedButton(onClick = onClick) {
                Text(buttonText, fontSize = 12.sp)
            }
        } else {
            Text("已授权", color = Color(0xFF2E7D32), fontSize = 12.sp)
        }
    }
}