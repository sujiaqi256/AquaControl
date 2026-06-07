# AquaControl - 宿舍热水智能控制

一款基于 BLE（蓝牙低功耗）的宿舍热水控制器 Android 应用，支持语音控制和内置音乐播放器。

## 功能概述

- **BLE 热水控制** — 通过蓝牙连接热水控制器硬件，实现远程开关热水
- **语音控制** — 支持中文语音指令（"开热水"/"关水"），关水需二次确认防误触
- **WASM 密钥派生** — 通过隐藏 WebView 运行 WASM 模块完成设备认证
- **内置音乐播放器** — 完整的播放列表管理、收藏、播放控制功能
- **调试日志面板** — 实时显示 BLE 协议层的 hex 数据包

## 技术栈

| 类别 | 技术 |
|------|------|
| 语言 | Kotlin 2.2.10 |
| UI 框架 | Jetpack Compose + Material 3 |
| 导航 | Navigation Compose 2.7.7 |
| 架构 | 单 Activity + MVVM（音乐模块） |
| BLE | Android BluetoothGatt API |
| 持久化 | Gson JSON 文件（无 Room） |
| 图片加载 | Coil 2.6.0 |
| 构建 | Gradle 9.4.1 (Kotlin DSL) + AGP 9.2.1 |
| SDK | compileSdk 36 / minSdk 23 / targetSdk 36 |

## 项目结构

```
app/src/main/java/com/aquacontrol/app/
├── MainActivity.kt          # 主界面：BLE 控制 UI、语音识别、导航（703 行）
├── WaterBleManager.kt       # BLE 扫描/连接/GATT 回调/协议命令（609 行）
├── WaterProtocolEngine.kt   # WASM 密钥派生引擎（231 行）
├── MusicViewModel.kt        # 音乐播放状态管理（171 行）
├── Song.kt                  # 歌曲数据类（12 行）
└── ui/theme/
    ├── Color.kt
    ├── Theme.kt
    └── Type.kt
```

## BLE 通信协议

### 连接参数
- **Service UUID**: `0000f1f0-0000-1000-8000-00805f9b34fb`
- **Write Characteristic**: `f1f1`
- **Notify Characteristic**: `f1f2`

### 协议命令

| 命令 | 字节 | 说明 |
|------|------|------|
| 握手 | `0xB0` | 建立连接后的初始握手 |
| 认证请求 | `0xAE` | 设备发送认证挑战 |
| 认证响应 | `0xAF` | App 回复认证结果（成功 `0x55`） |
| 开水 | `0xB2` | 打开热水 |
| 关水 | `0xB3`/`0xB4` | 关闭热水 |
| 心跳 | `0xBA`/`0xBC` | 保活机制 |
| 拒绝连接 | `0xC8` | 设备拒绝连接 |

### 数据包格式
```
前缀: 0xFE 0xFE 0x09
命令: [cmd_byte]
数据: [payload...]
校验: CRC-8
```

### 认证流程
1. App 发送握手命令 (`0xB0`)
2. 设备返回认证挑战 (`0xAE`)，包含 counter 和 salt
3. App 通过 WASM 模块派生 4 字节密钥
4. 密钥与设备名末 4 字符异或，生成认证响应
5. 设备返回认证结果 (`0xAF`)

## 语音指令

| 语音 | 动作 | 备注 |
|------|------|------|
| "开热水" / "开水" | 打开热水 | 单次确认 |
| "关水" / "关热水" | 关闭热水 | **需二次确认** |

## 音乐播放器

### 功能
- 播放列表管理（创建、JSON 导入、删除）
- 播放控制（播放/暂停/上一首/下一首/进度拖拽/音量）
- 歌曲收藏
- 专辑封面加载（通过 Coil 从 URL 加载）

### JSON 导入格式
```json
[
  {
    "id": "1",
    "title": "歌曲名",
    "artist": "歌手",
    "coverUrl": "https://...",
    "audioPath": "/path/to/audio.mp3"
  }
]
```

### 数据持久化
- 播放列表：`playlists.json`（应用内部存储）
- 收藏列表：`favorites.json`（应用内部存储）

## 权限

| 权限 | 用途 |
|------|------|
| `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` | BLE 设备扫描与连接 |
| `ACCESS_FINE_LOCATION` | BLE 扫描所需 |
| `RECORD_AUDIO` | 语音控制 |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` | 音乐播放 |
| `INTERNET` | 专辑封面图片加载 |

## 构建与运行

### 环境要求
- Android Studio (推荐最新版本)
- JDK 11+
- Android SDK 36

### 构建步骤
```bash
# 克隆项目后
./gradlew assembleDebug

# APK 输出路径
# app/build/outputs/apk/debug/app-debug.apk
```

### 仓库镜像
项目配置了中国镜像源以加速依赖下载：
- 腾讯云 Maven 镜像
- 阿里云 Maven 镜像

## 注意事项

- WASM 二进制以 base64 编码内嵌在 `WaterProtocolEngine.kt` 中（`WASM_JS` 常量）
- Release 构建未启用混淆（`isMinifyEnabled = false`）
- BLE 协议代码移植自 HTML/JS 版本的 waterctl 项目
- 关水操作需语音二次确认，防止误操作

## 包信息

- **包名**: `com.aquacontrol.app`
- **应用名**: AquaControl
- **最低支持**: Android 6.0 (API 23)
- **目标版本**: Android 16 (API 36)
