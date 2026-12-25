# CoyoteHub（Android 原生 Kotlin + Jetpack Compose）

面向 **Android 12+（minSdk 31 / targetSdk 35，目标测试机 Realme GT6 / Realme UI）** 的多设备 BLE 协议控制与多锚点 RSSI 定位应用。

## 支持的设备协议（依据 `dungeonlab-open/dglab-bluetooth-protocol`）

| 设备型号 | 广播名 | 协议实现 |
| :--- | :--- | :--- |
| Coyote V3 主机 | `47L121000`（支持无名候选探测） | `0xB0` / `0xBF` / `0xB1`、序列号超时丢弃正向增量、A/B 双通道、软上限与平衡参数、电量 |
| Coyote V2 主机 | `D-LAB ESTIM01` | `0x1507` 初始化 `0A D0 07`、`PWM_AB2` / `PWM_A34` / `PWM_B34` 小端打包、V2↔V3 参数换算 |
| Pawprint V1.0 / V1.1 | `47L120100` / `47L120300` | 连接即发 `0x50` 保活、0x00/0x03/0x04/0x05/0x0F、`D0` 直传、`0x5F`/`0x60`/`0x70` |
| Pawprint V2.0 | `47L120500` | 兼容 V1.1 全部指令 + 力度/位置按钮、光敏组合模式 `0x11`/`0x12`、`0x80` 光敏检测 (`F1 0x81`) |
| Civet 气压传感器 | `47L124000` | `0x50` 100ms 气压上报、`D0` 小端 Int16 kPa 解析、`0x66` 归零与屏幕旋转 |
| Opossum 控制器 | `47L127000` | `MTU 144`、`0x50` 按键上报、`0xB0` 双通道输出、`0xB3` 自动适配 fw≤3 / fw≥4、`0xB2` 24B 刷屏、`D0` 11 键解析 |

## 功能模块

- **自动发现与连接队列**：占空比扫描、30s 限流保护（避免 Android status=6）、无名候选 `0x180C` 服务探测
- **多选 / 分组群控**：支持相对增减（按软上限封顶）、软上限百分比联动、统一绝对值、仅独立控制 4 种模式
- **可配置策略页**：连接后初始化策略、物理旋钮回调策略（硬件下调同步并暂停输出）、断连重连策略、淡入时长、相位同步、`0xBF` 默认参数
- **波形 / 序列化 / 音频映射 / 定时序列**：12 组内置波形、16 步编辑画布、`COYOTEHUB:` 分享码 / JSON / V3 8 字节 HEX 导入导出、AudioRecord RMS 映射、循环序列引擎
- **多锚点 RSSI 定位**：同局域网 UDP 广播（端口 `47470`）及单播对端 IP 协作；1D 卡尔曼滤波 + 1m 基准校准；2 锚点双圆交点解（可选半平面筛选）、3～N 锚点 WLS 加权最小二乘求解
- **多传输后端接口**：内置模拟器（9 台虚拟设备） / Android BLE / USB OTG ESP32 串口网关 / LAN ESP32 WebSocket 网关
- **诊断与可选 Root 工具**：10Hz 主时钟抖动与发包统计、GATT 133 计数、限流命中监控、Root 白名单/蓝牙栈重启/HCI snoop 开关

## 协议验证范围

协议编解码依据公开蓝牙协议文档与官方 HEX 示例实现并经单元测试逐字节校验；不包含任何闭源固件二进制文件。

## 构建

```bash
gradle assembleDebug testDebugUnitTest
```
产物：`app/build/outputs/apk/debug/app-debug.apk`
