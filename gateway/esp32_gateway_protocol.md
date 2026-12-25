# ESP32 / nRF52840 扩展网关协议规范（NDJSON / WebSocket）

CoyoteHub 手机端已内置 **USB OTG 串口网关** (`UsbSerialGatewayTransport`) 与 **局域网 WebSocket 网关** (`LanGatewayTransport`) 两个扩展后端。只需在 ESP32-S3 / ESP32-C3 / nRF52840 上跑一层极简透传固件，即可突破单部手机的蓝牙并发上限（每块 ESP32 稳控 3～5+ 台），并可同时充当**多机定位基站**。

## 行分隔 JSON（NDJSON，USB 串口默认 115200 bps）或 WebSocket 文本帧

### 手机端 -> 网关（指令）

```json
{"cmd":"scan","enable":true,"probeUnnamed":false}
{"cmd":"connect","address":"AA:BB:CC:DD:EE:FF","type":"COYOTE_V3"}
{"cmd":"disconnect","address":"AA:BB:CC:DD:EE:FF"}
{"cmd":"write","address":"AA:BB:CC:DD:EE:FF","svc":"0000180c-0000-1000-8000-00805f9b34fb","char":"0000150a-0000-1000-8000-00805f9b34fb","hex":"B00000000A0A0A0A000A141E0000000000000065","noResp":true}
{"cmd":"battery","address":"AA:BB:CC:DD:EE:FF"}
{"cmd":"rssi","address":"AA:BB:CC:DD:EE:FF"}
```

### 网关 -> 手机端（事件）

```json
{"event":"discovered","address":"AA:BB:CC:DD:EE:FF","name":"47L121000","rssi":-58}
{"event":"connected","address":"AA:BB:CC:DD:EE:FF"}
{"event":"disconnected","address":"AA:BB:CC:DD:EE:FF","reason":"timeout"}
{"event":"notify","address":"AA:BB:CC:DD:EE:FF","char":"0000150b-0000-1000-8000-00805f9b34fb","hex":"B1010A00"}
{"event":"battery","address":"AA:BB:CC:DD:EE:FF","percent":85}
{"event":"rssi","address":"AA:BB:CC:DD:EE:FF","rssi":-60}
```
