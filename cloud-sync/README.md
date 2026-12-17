# Cloudflare Workers 私有云同步后端（可选）

如果你希望在电脑端 AI 对话或自动化脚本中直接读取手机端刚同步完的训练与生理数据，可以使用本目录提供的轻量 **Cloudflare Workers + KV** 私有同步后端（免费额度即可稳定运行）。

> 完全可选：不使用云端同步时，App 所有读取、对齐与分析均可 **100% 在手机本地离线完成**，并通过「免 Key 一键复制提示词」粘贴给任意大模型。

---

## 3 步部署自己的私有节点

### 1. 创建 KV 命名空间并填写配置
```bash
cd cloud-sync
npx wrangler login
npx wrangler kv namespace create FIT_KV
cp wrangler.example.jsonc wrangler.jsonc
```
把上一步输出的 KV `id` 填入 `wrangler.jsonc` 中的 `kv_namespaces[0].id`（如有个人域名，也可在 `routes` 中绑定 `custom_domain: true`）。

### 2. 生成并设置私有认证密钥
使用 PowerShell 或 OpenSSL 生成一段 64 位随机十六进制密钥，然后作为 Worker Secret 上传：
```bash
npx wrangler secret put SYNC_TOKEN
```
同时在本地复制凭证模板用于电脑端拉取脚本（已被 `.gitignore` 忽略，不会提交）：
```bash
cp .sync-credentials.example.json .sync-credentials.json
```

### 3. 部署并拉取数据
```bash
npx wrangler deploy
```
1. 打开手机 App → **设置 → 4. 云端自动同步**，填入你的 Worker 地址和 `SYNC_TOKEN`；
2. 电脑端需要读取时运行：
   ```bash
   python tools/fetch_cloud_latest.py
   ```
   最新快照、Markdown Prompt 与 7 天真机自检日志会保存至 `synced_data/`。

---

## 接口说明
- `GET /health`：公开健康检查（返回 `{ ok: true, service }`）
- `POST /sync`：Bearer Token 鉴权，接收 App 上传的融合快照、`promptMarkdown` 与 `diagnosticDump`
- `GET /latest/meta`：最新同步元信息
- `GET /latest/prompt`：最新生成的 NSCA-CSCS 分析提示词 Markdown
- `GET /latest/diagnostic`：最新 7 天真机自检日志
- `GET /latest`：完整 JSON 快照
- `GET /history`：按日期索引的历史 Key 列表
