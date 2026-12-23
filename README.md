# 练表联动 (`OpenGymHealthBridge`)

[![Android CI](https://img.shields.io/badge/Android-minSdk%2028%20%7C%20targetSdk%2036-3DDC84?logo=android&logoColor=white)](.github/workflows/android-ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Latest Release](https://img.shields.io/badge/Release-v1.3.1-teal)](CHANGELOG.md)

**不用在手表上装任何第三方 App**，把 **智能手表（经 Android Health Connect）的高频生理数据** 与开源力量训练工具 **[openGym](https://github.com/DuarteSantos8/openGym)** 的 **精确训练组/重量记录** 按时间轴融合对齐，精准切出**每一组动作的发力心率与组间回落**，并一键打包交给 AI（Gemini 等大模型）做 NSCA-CSCS 视角深度复盘。

---

## 为什么做这个 App？

很多轻智能手表（例如 OPPO Watch S / 小米手环与部分长续航 RTOS 手表）不能像 Wear OS 那样侧载第三方健身软件，但它们在开启运动时**已经在用每秒 1 次（1Hz）记录心率并写入 Android Health Connect**；与此同时，**openGym** 在手机上打勾完成每一组时，也会在本地备份中写入**精确到毫秒的完成时间戳 `at`**。

**练表联动 (`OpenGymHealthBridge`)** 做的事情就是把这两份孤立数据在手机端严丝合缝拼在一起：
- 你练完无需手动导出比对，打开 App 即可自动对齐「每一组做了几公斤几下 + 当组峰值心率 + 真实组间休息几分几秒 + 组间心率回落多少」；
- 一键生成零幻觉、结构化的训练生理数据包，支持 **直接调用 Gemini API** 或 **免 Key 复制给任意 AI**。

---

## 核心特性

- **1Hz 逐组心率与组间恢复时间轴 (`v1.2.0`)**
  - 自动解析 openGym 每组打勾时间 `at`，切分该组发力窗口与组间休息窗口（自动过滤事后连点补勾 <5 秒的伪窗口与稀疏采样）；
  - 直观显示每组 `♥ 平均/峰值 bpm` 与 `休 X分X秒 → 最低bpm (-回落幅度)`。
- **Health Connect 官方去重与防误判 (`v1.1.2`)**
  - 每日步数与热量使用 `aggregateGroupByPeriod(Period.ofDays(1))`，彻底避免「手机 + 手表双计步」以及厂商同时写逐分钟切片与汇总切片导致的热量翻倍；
  - 睡眠计算扣除 `awake` 清醒阶段并合并同一晚拆分的跨夜分段。
- **夜间心率 P10 推算静息心率 & 呼吸频率恢复监测 (`v1.1.0` / `v1.3.1`)**
  - 当部分手表生态未向 Health Connect 写入原生 `RestingHeartRateRecord` 或 `HRV` 时，自动从夜间睡眠段心率采样（`>=20` 点）提取 P10 分位作为静息心率参考，并接入 `RespiratoryRateRecord`（呼吸频率，次/分）辅助判断恢复状态与疲劳预警，且不再反复提示开启设备不支持的 HRV 同步。
- **openGym 零打扰自动读取**
  - 一次性通过 SAF 授权绑定 openGym 的「自动备份文件夹」（`Documents/openGym` 等），自动识别最新 `opengym-backup-*.json`，也支持手动导入 `.json` / `.zip` / `.csv`（内置 5,632 个双语动作库）。
- **AI 教练模式二选一（支持离线与零 API Key）**
  - **免 Key 模式**：一键复制打包好的结构化 Prompt，粘贴到 Gemini / ChatGPT / DeepSeek 即可分析；
  - **直连模式**：填入 Gemini API Key 与自定义代理 Base URL，在 App 内直接拉取可用模型并保存最多 30 份历史报告。
- **可选：Cloudflare Workers + KV 私有云同步**
  - 附带一键自建模板 [`cloud-sync/`](cloud-sync/README.md)，让桌面端 AI 或脚本可直接拉取你刚同步好的训练报告。
- **7 天真机原始数据自检 (Diagnostic Dump)**
  - 内置一键体检面板，打印各 Health Connect 权限状态、数据源包名、睡眠原始分段、热量去重对比以及 openGym 字段覆盖率。
- **应用内自动检查与一键下载安装 (`v1.3.0`)**
  - 自动检查 GitHub Releases 最新正式版，弹窗展示更新日志、应用内实时进度下载、APK 完整性校验与系统安装引导（国内网络可在设置页选填下载加速前缀）。

---

## 设备与生态兼容性

| 端侧 | 兼容范围 | 说明 |
| :--- | :--- | :--- |
| **手表 / 手环** | 任意支持写入 **Android Health Connect** 的穿戴设备 | 已实测 OPPO Watch S（ColorOS + OPPO 健康）；小米、华为第三方中转、三星 Galaxy Watch、Pixel Watch、Garmin 等同理可用（训练时建议在手表开启一次运动以维持 1Hz 心率采样） |
| **力量训练 App** | **[openGym](https://github.com/DuarteSantos8/openGym)** | 建议在 openGym 中开启「设置 → 数据与备份 → 变更时自动备份」，并在训练中做完每组即时打勾 |
| **手机系统** | Android 9+ (`minSdk 28`, `targetSdk 36`) | 需系统已内置或安装 Health Connect |

---

## 3 分钟快速上手

### 第 1 步：打开数据源开关
1. **健康 App → Health Connect**：在手表配套 App（如 OPPO 健康「数据共享 → Health Connect」）中开启心率、睡眠、步数、血氧、锻炼记录、热量读写。
2. **openGym 自动备份**：进入 `openGym → 设置 → 数据与备份`，打开 **变更时自动备份**（默认保存到 `文档/openGym`）。

### 第 2 步：在「练表联动」授权与绑定
1. 前往仓库 **Releases** 下载最新 APK 安装到手机（或点击右上角进入 **演示模式** 先体验效果）。
2. 打开 App → **设置**：
   - **1. OPPO 健康 / Health Connect**：点击 **请求/检查权限** 并勾选全部只读权限；
   - **2. openGym 训练数据接入**：点击 **绑定备份目录**，选中刚才的 `openGym` 目录；
   - （可选）在 **3. Gemini API 配置** 填写 API Key，或在 **4. 云端自动同步** 填写自建 Cloudflare Worker 地址与密钥。

### 第 3 步：查看逐组数据与 AI 复盘
- 打开 **训练** 页：点击任意一次训练展开，即可看到心率区间分布图以及每个动作**每一组的发力心率与组间恢复**；
- 打开 **AI分析** 页：选择分析目标（周期复盘 / 单次精析 / 恢复预警 / 下周微调），点击 **API 一键生成** 或 **免 Key 复制提示词**。

---

## 隐私与安全承诺

- **Local-First（本地优先）**：所有 Health Connect 与 openGym 解析、时间轴对齐默认 100% 在手机本地运行，不上传任何第三方统计平台；
- **私有同步完全可控**：云端同步功能默认关闭地址留空，仅在你主动配置自己的 Cloudflare Worker URL 与 Bearer Token 后才会上传；
- **输入防呆清洗**：内置 [`InputSanitizer`](app/src/main/java/com/fitbridge/opengymhealth/data/InputSanitizer.kt)，粘贴密钥时自动剔除多余换行与说明文字。

---

## 开发者构建

- **环境要求**：JDK 21、Android SDK (`compileSdk 36.1` / `minSdk 28` / `targetSdk 36`)、Gradle 9.4.1 (AGP 9.1.1)
- **标准构建与测试**：
  ```bash
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
  ```
- **签名一致提示（针对应用内更新）**：应用内下载覆盖安装要求新旧 APK 使用同一签名证书；从本地机器发布的 Debug/Release 包或使用同一 keystore 签名的后续版本可直接原地覆盖更新。
- **Windows 中文路径提示**：若项目路径包含非 ASCII 字符导致 AGP 报错，可先挂载虚拟盘符再构建：
  ```powershell
  subst Y: "<项目根目录>"
  Push-Location Y:\
  .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
  Pop-Location
  subst Y: /D
  ```
- **可选私有云部署**：参见 [`cloud-sync/README.md`](cloud-sync/README.md)。

---

## 致谢与协议

- 力量训练数据结构与动作库词表适配自优秀开源项目 **[DuarteSantos8/openGym](https://github.com/DuarteSantos8/openGym)**。
- 本项目基于 **[MIT License](LICENSE)** 开源。
