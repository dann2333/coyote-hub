package com.coyotehub.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.data.ConnectionState
import com.coyotehub.app.data.TransportMode
import com.coyotehub.app.ui.components.StatusPill
import com.coyotehub.app.ui.screens.AccessoriesScreen
import com.coyotehub.app.ui.screens.ControlScreen
import com.coyotehub.app.ui.screens.DiagnosticsScreen
import com.coyotehub.app.ui.screens.LocalizationScreen
import com.coyotehub.app.ui.screens.SettingsScreen
import com.coyotehub.app.ui.screens.WaveformsScreen
import com.coyotehub.app.ui.theme.HubColors

private data class NavTab(val label: String, val icon: ImageVector)

private val NAV_TABS = listOf(
    NavTab("群控", Icons.Default.GridView),
    NavTab("定位", Icons.Default.MyLocation),
    NavTab("波形", Icons.Default.GraphicEq),
    NavTab("配件", Icons.Default.Extension),
    NavTab("诊断", Icons.Default.Speed),
    NavTab("设置", Icons.Default.Settings)
)

@Composable
fun CoyoteHubRoot(
    viewModel: MainViewModel,
    onRequestAudioPermission: () -> Unit,
    onRequestBluetoothPermissions: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val appData by viewModel.appData.collectAsState()
    val devices by viewModel.devices.collectAsState()
    val scanning by viewModel.activeScanning.collectAsState()
    val wheelAlert by viewModel.wheelLockAlert.collectAsState()
    val toast by viewModel.toastMessage.collectAsState()
    val snackHost = remember { SnackbarHostState() }

    LaunchedEffect(toast) {
        val m = toast ?: return@LaunchedEffect
        snackHost.showSnackbar(m)
        viewModel.clearMessage()
    }

    val onlineCount = devices.count { it.connectionState == ConnectionState.CONNECTED }
    val selectedOnline = devices.count { it.selected && it.connectionState == ConnectionState.CONNECTED }

    Scaffold(
        containerColor = HubColors.Bg,
        snackbarHost = { SnackbarHost(snackHost) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HubColors.Surface)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "CoyoteHub 群控台",
                            color = HubColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill(
                                text = when (appData.settings.transportMode) {
                                    TransportMode.SIMULATOR -> "模拟模式"
                                    TransportMode.ANDROID_BLE_ONLY -> "本机BLE"
                                    TransportMode.HYBRID_ALL -> "多端融合"
                                },
                                color = if (appData.settings.transportMode == TransportMode.SIMULATOR) HubColors.Amber else HubColors.Teal
                            )
                            Text(
                                text = "在线 $onlineCount · 已选 $selectedOnline",
                                color = HubColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = { viewModel.toggleScanning() }) {
                            Icon(
                                imageVector = if (scanning) Icons.Default.BluetoothSearching else Icons.Default.PanTool,
                                contentDescription = "扫描开关",
                                tint = if (scanning) HubColors.Cyan else HubColors.TextSecondary
                            )
                        }
                        Button(
                            onClick = { viewModel.controller.emergencyStopAll() },
                            colors = ButtonDefaults.buttonColors(containerColor = HubColors.Crimson),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("急停", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (wheelAlert != null) {
                    Spacer(Modifier.size(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HubColors.Crimson.copy(alpha = 0.16f))
                            .border(1.dp, HubColors.Crimson.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = HubColors.Amber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(wheelAlert.orEmpty(), color = HubColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.controller.dismissWheelLockAlert() }) {
                            Text("知道了", color = HubColors.Cyan, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HubColors.Surface)
                    .border(1.dp, HubColors.Border)
                    .navigationBarsPadding()
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                NAV_TABS.forEachIndexed { idx, tab ->
                    val active = idx == selectedTab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) HubColors.Cyan.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { selectedTab = idx }
                            .padding(vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (active) HubColors.Cyan else HubColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) HubColors.Cyan else HubColors.TextSecondary
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> ControlScreen(viewModel)
                1 -> LocalizationScreen(viewModel)
                2 -> WaveformsScreen(viewModel, onRequestAudioPermission)
                3 -> AccessoriesScreen(viewModel)
                4 -> DiagnosticsScreen(viewModel, onRequestBluetoothPermissions)
                5 -> SettingsScreen(viewModel)
            }
        }
    }
}
