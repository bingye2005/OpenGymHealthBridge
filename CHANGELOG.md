# 更新日志 (Changelog)

## v1.3.1
- **新增读取「呼吸频率」(`RespiratoryRateRecord`)**：接入 Health Connect 呼吸频率只读权限、每日均值汇总、近期恢复异常提醒（高于中位 ≥2.0 次/分）及 7 天真机自检。
- **优化 HRV 缺失时的 AI 提示词策略**：当穿戴设备未向 Health Connect 写入 `HeartRateVariabilityRmssdRecord` 时，自动省略流水里重复的 `HRV:-` 列，并引导 AI 直接结合夜间心率 P10、呼吸频率、1 分钟心率恢复（HRR1）与深睡/REM 综合评估恢复，不再反复提示开启同步。

## v1.3.0
- **新增应用内自动检测与一键更新**：
  - 启动时每 6 小时自动检测 GitHub Releases 新版本（也可在「设置 → 6. 应用版本与在线更新」随时手动检查，支持关闭自动检测或忽略指定版本）；
  - 底部「设置」图标自动显示红点角标提示，弹窗展示更新日志与安装包体积，支持**应用内实时进度下载**、取消下载、ZIP/APK 文件头校验与 Android 8+ 安装授权引导；
  - 可选配置 GitHub 下载加速镜像前缀，并提供「浏览器打开」兜底。

## v1.2.1
- **修复启动并发自动同步竞态**：`refreshHealthConnect()` 与 `reloadOpenGymFolder()` 改为在启动协程前同步置位加载状态，`maybeAutoSyncToCloud()` 会等待 Health Connect 与 openGym 双方数据全部就绪后再触发自动同步，避免先上传半成品快照被 5 秒防抖拦截。
- **开源脱敏与公开版整理**：移除默认示例域名与个人测试密钥，完善 MIT 开源协议、Cloudflare 部署模板与 GitHub Actions CI。

## v1.2.0
- **逐组时间轴精准对齐（无需手表装 App）**：解析 openGym 备份中每组的毫秒级打勾完成时间 `at`（含双侧动作继承）及可选 `hr` / `restHr`，与 Health Connect 高频 1Hz 心率样本逐组对齐。
- **每组 4 项精细指标**：自动计算每组发力平均/峰值心率、真实组间休息时长、组间最低心率及心率回落幅度（自动过滤事后连点补勾伪窗口与稀疏采样）。
- **UI / Prompt / 云端全链路升级**：训练详情页支持按组展开查看时间轴与回落幅度，AI 提示词与云端同步附带逐组心率标记。

## v1.1.2
- **修复训练与每日热量翻倍双算**：`FusionEngine` 改为时间区间去重掩码（优先保留细粒度切片），手表运动记录改用 Health Connect 官方 `aggregate()`。
- **修复多端步数重复累加**：每日步数与每日热量改用 `aggregateGroupByPeriod(Period.ofDays(1))` 官方去重聚合，并在 7 天自检中增加「原始累加 vs HC 官方去重」逐日对照。

## v1.1.1
- **修复粘贴带换行/中文密钥导致闪退**：新增 `InputSanitizer`，在 `SettingsStore` 启动自动清理历史脏数据，输入框实时拦截过滤，并将 `CloudSyncClient` / `GeminiClient` 请求构造移入异常保护区。

## v1.1.0
- **新增私有云端自动同步**：支持将融合报告与自检日志上传至自建 Cloudflare Workers + KV 节点。
- **新增 7 天真机原始数据自检 (Diagnostic Dump)**：直观排查权限、数据来源、睡眠分段与热量重叠。
- **修复 4 项早期数据问题**：RHR 缺失时提供夜间睡眠心率 P10 推算参考、睡眠实际时长扣除清醒时间并合并跨夜分段、补全 RIR 与动作/组备注解析。

## v1.0.0
- 首个可用版本：Health Connect 数据读取 + openGym 目录自动读取（JSON/ZIP/CSV）+ 时间轴融合引擎 + Material 3 仪表盘 + Gemini API / 免 Key 一键复制提示词。
