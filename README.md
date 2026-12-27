# AI 每日简报

个人自用的 AI 行业每日简报：**GitHub 公开仓库 + GitHub Actions 云端生成 + 原生 Android App**。  
App 不需要任何 Token，只读公开的 JSON 数据；`DEEPSEEK_API_KEY` 只保存在 GitHub Secrets，由云端工作流使用。

- 安卓端：Kotlin + Jetpack Compose + Room，全中文界面，深浅色跟随系统。
- 目标设备：小米 Turbo 4（Android 17 / HyperOS）；最低 Android 8.0（API 26），targetSdk 37。
- 当前交付 APK 已内置公开仓库 `weishuiershouye/-`（分支 `main`）。

---

## 1. 功能一览

| 模块 | 说明 |
| --- | --- |
| 今日简报 | 展示当天 5~10 条精选，标题、中文摘要、分类、来源、原文链接 |
| 分类分栏 | 全部 / 模型发布 / 开源 / 融资 / 论文 / 政策 |
| 收藏 | 本地 Room 持久保存，重启、离线、覆盖安装后保留 |
| 搜索 | 按标题、摘要、来源、分类检索，含本地缓存与收藏 |
| 历史回看 | 从 `data/index.json` 读取可回看日期，按日期拉取归档 |
| 手动刷新 | 右上角刷新按钮；断网时自动回退到本地缓存并标注 |
| 离线缓存 | 简报与历史归档写入 Room；无网络也能读最近缓存 |
| 数据源切换 | 默认 GitHub Raw → fastly.jsdelivr.net → ghproxy 自动回退，也可手动指定或填自定义 JSON URL |
| 旧缓存识别 | 返回日期早于北京时间今天就继续尝试下一个地址；全部过期时取最新一份并在界面标明日期 |
| 每日提醒 | 默认每天 07:00，可在设置页改时间；精确闹钟不可用时降级为非精确提醒 |
| 权限与保活 | `POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`；HyperOS 省电策略、自启动、通知权限引导 |

---

## 2. 目录结构

```text
ai-daily-brief/
├─ .github/workflows/
│  ├─ daily-brief.yml          # 每日抓取 + DeepSeek 摘要 + 提交数据
│  └─ build-apk.yml            # 云端测试 + 签名 Release APK + 上传 Artifact
├─ config/sources.json         # 来源列表、模型名、重试与精选数量配置
├─ data/
│  ├─ latest.json              # 最新一期（工作流首次运行后生成）
│  ├─ index.json               # 可回看的全部日期
│  └─ archive/YYYY-MM-DD.json  # 每日归档（北京时间日期）
├─ schema/
│  ├─ latest.schema.json       # latest / archive 字段结构
│  ├─ index.schema.json        # index 字段结构
│  └─ sources.schema.json      # 来源配置结构
├─ scripts/
│  ├─ fetch_news.py            # 抓取流水线入口
│  ├─ validate_data.py         # 校验 latest / index / 全部归档
│  └─ daily_brief/             # 配置、抓取、校验、摘要、流水线模块
├─ tests/                      # Python 单元测试（44 个）
├─ android/                    # Android 工程（Gradle wrapper 9.9.4）
└─ dist/                       # 本地构建产物（不提交 Git）
```

---

## 3. JSON 字段结构

脚本写出的数据与 App 校验逻辑共用 `schema/*.schema.json`。

### 3.1 `data/latest.json` 与 `data/archive/YYYY-MM-DD.json`

```json
{
  "schema_version": 1,
  "date": "2026-12-27",
  "generated_at": "2026-12-27T05:23:10+08:00",
  "timezone": "Asia/Shanghai",
  "model": "deepseek-flash",
  "items": [
    {
      "id": "0123456789abcdef",
      "title": "中文标题，模型名保留英文",
      "summary": "只能基于抓取到的标题、摘要或仓库元数据生成的中文摘要",
      "category": "模型发布",
      "source": "OpenAI News",
      "source_id": "openai",
      "url": "https://example.com/original-article",
      "published_at": "2026-12-26T10:00:00+08:00"
    }
  ],
  "meta": {
    "candidate_count": 120,
    "selected_count": 8,
    "sources_ok": 11,
    "sources_failed": 4,
    "sources": [
      { "id": "openai", "name": "OpenAI News", "ok": true, "fetched": 6, "error": null }
    ]
  }
}
```

字段说明：

| 字段 | 说明 |
| --- | --- |
| `schema_version` | 固定 `1` |
| `date` | 简报所属日期 `YYYY-MM-DD`，**北京时间** |
| `generated_at` | 生成时间，ISO 8601，带 `+08:00` |
| `timezone` | 固定 `Asia/Shanghai` |
| `model` | 摘要模型名，默认 `deepseek-flash`，可配置 |
| `items` | 5~10 条；同一期内 `id` 与 `url` 都不重复 |
| `items[].id` | 代码取规范化原文链接的 SHA-1 前 16 位，收藏与历史合并的稳定主键 |
| `items[].title` | 中文标题，1~200 字符 |
| `items[].summary` | 中文摘要，10~800 字符；只基于抓取内容，不补充、不编造 |
| `items[].category` | 只能是 `模型发布` / `开源` / `融资` / `论文` / `政策` |
| `items[].source` / `source_id` | 展示名与配置中的稳定来源 id |
| `items[].url` | 原文链接，由代码从候选数据带入；模型只返回候选 id，不能生成链接 |
| `items[].published_at` | 原文发布时间；统一为 ISO 8601，来源未提供时为 `null`，也由代码带入 |
| `meta` | 候选数、入选数、来源成功/失败统计与逐来源健康状态（错误信息截断，不含密钥） |

> 上面的 JSON 仅示意字段结构，链接与摘要是占位内容；真实数据由每日工作流生成到 `data/`。首次运行工作流之前仓库里没有 `latest.json`，App 会显示“暂无简报”的提示，这是正常现象。

### 3.2 `data/index.json`

```json
{
  "schema_version": 1,
  "latest": "2026-12-27",
  "dates": ["2026-12-27", "2026-12-26"],
  "updated_at": "2026-12-27T05:23:10+08:00"
}
```

`dates` 倒序、不重复，每个日期对应 `data/archive/<date>.json`。

---

## 4. 云端数据流水线

工作流文件：`.github/workflows/daily-brief.yml`

- 定时：`cron: "17 21 * * *"`。GitHub Actions 使用 UTC，21:17 UTC 即**北京时间次日 05:17**；给定时任务排队延迟留出到 07:00 前的余量。
- 手动：Actions → **每日生成 AI 简报** → Run workflow（分支选 `main`）。
- 权限：`permissions: contents: write`，提交步骤只做 `git add data/latest.json data/index.json data/archive`。
- 并发：`daily-brief-data`，不取消正在进行的运行，避免两次提交互相覆盖。

执行步骤：

1. 运行 44 个 Python 单元测试（`python -W error::ResourceWarning -m unittest discover -s tests -v`）。
2. 执行 `python scripts/fetch_news.py`，在 `DEEPSEEK_API_KEY` 环境变量下运行。
3. 执行 `python scripts/validate_data.py`，校验 `latest.json`、`index.json` 和全部归档。
4. 有变化则提交并推送；无变化则不产生提交。

抓取与摘要行为：

- 来源配置在 `config/sources.json`，共 15 个启用来源：
  - 官方动态：OpenAI News、Google AI Blog、Google DeepMind、Anthropic News；
  - 开源：GitHub Trending、Hugging Face 热门模型、Hugging Face Daily Papers；
  - 融资：TechCrunch Startups、Crunchbase News；
  - 政策：The White House、NIST News、EU Digital Strategy、UK DSIT；
  - 综合/AI 媒体：TechCrunch AI、量子位。
- 单个来源失败只记录到日志与 `meta.sources`，然后跳过；所有来源都失败或候选为空时抛出错误、工作流失败，**不会覆盖已有的 `latest.json`**。
- 使用 DeepSeek 官方 Chat Completions 接口：`POST {api_base}/chat/completions`，默认 `api_base=https://api.deepseek.com`，`response_format={"type":"json_object"}`，`temperature=0`。默认模型 **`deepseek-flash`**，可在 `config/sources.json` 的 `llm.model` 修改；没有使用已停用的 `deepseek-chat`。
- 模型只负责去重、筛选、分类、生成中文标题与摘要，返回 `{ "items": [ { "candidate_id": "...", "title": "...", "summary": "...", "category": "..." } ] }`。代码按 `candidate_id` 回填 `id`、`url`、`published_at`、`source`、`source_id`、`source`，模型输出中额外夹带的链接/时间不会被采用。
- 模型返回 JSON 会做结构、枚举、数量、ID 存在性、重复项、长度、摘要与原文文本依据等校验；不合格自动重试，超过 `llm.max_retries` 后本次生成失败并保留原数据。
- 日期全部按 Beijing / `Asia/Shanghai` 计算；每次成功生成会同时更新 `data/latest.json`、`data/archive/<date>.json` 和 `data/index.json`。

本地可配置项（`config/sources.json`）：

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `llm.model` | `deepseek-flash` | 可改为其它 DeepSeek 模型 |
| `llm.api_base` | `https://api.deepseek.com` | 也支持环境变量 `DEEPSEEK_API_BASE` 覆盖（仅 HTTPS 或 localhost HTTP） |
| `llm.max_retries` | `3` | 模型返回不合格或暂时失败时的重试次数 |
| `llm.max_tokens` | `8192` | 单次请求最大输出 token |
| `min_items` / `max_items` | `5` / `10` | 每日精选数量范围 |
| `lookback_days` | `4` | 候选资讯回看窗口 |
| `candidate_limit` | `100` | 送入模型的最大候选数 |
| 环境变量 `DEEPSEEK_MODEL` | — | 临时覆盖模型名（优先于配置） |
| 环境变量 `HF_ENDPOINT` | `https://huggingface.co` | 覆盖 Hugging Face API 基地址 |

本地手动跑（不要把 Key 写进任何文件）：

```bash
# 仅使用 Python 标准库，无需 pip install（CI 使用 Python 3.13；本地建议 3.11+）
export DEEPSEEK_API_KEY="你的 Key"
python scripts/fetch_news.py
python scripts/validate_data.py
python -m unittest discover -s tests -v
```

实际运行 `fetch_news.py` 需要真实的 `DEEPSEEK_API_KEY`；没有 Key 时脚本会直接退出且不改动 `data/`。

---

## 5. 从零建仓库并推送

目标公开仓库已经创建为 `weishuiershouye/-`（默认分支 `main`）。如果 Fork 或改名，工作流会自动使用新仓库的 owner、名称和默认分支。

在项目目录执行（本机没有 GitHub 登录信息，推送前先完成一次 GitHub 登录/授权）：

```bash
cd ai-daily-brief
git init
git branch -M main
git add .
git commit -m "feat: AI 每日简报"
git remote add origin https://github.com/weishuiershouye/-.git
git push -u origin main
```

如果远端地址已存在，用 `git remote set-url origin <仓库地址>` 代替 `remote add`。  
`.gitignore` 已排除 `*.jks`、`*.keystore`、`android/local.properties`、`*.apk`、`dist/`、日志和 Python 缓存；**不要把密钥库、密码或 `.env` 提交到仓库**。

推送后，在 GitHub 仓库页面确认：

- 仓库是 **Public**；
- 默认分支为 `main`（Settings → General → Default branch）；
- Actions 已启用（Actions 标签页第一次会提示启用）。

---

## 6. 配置 GitHub Secrets

打开仓库 **Settings → Secrets and variables → Actions → New repository secret**，添加下面 5 个：

| Secret 名称 | 内容 |
| --- | --- |
| `DEEPSEEK_API_KEY` | DeepSeek 开放平台创建的 API Key；只放这里 |
| `KEYSTORE_BASE64` | 固定签名密钥库 `release.jks` 的 Base64（整段文本，无换行或带换行都可以，工作流会去掉空白） |
| `KEYSTORE_PASSWORD` | 密钥库密码（store password） |
| `KEY_ALIAS` | 密钥别名，例如 `aidailybrief` |
| `KEY_PASSWORD` | 私钥密码；PKCS12 密钥库请与 `KEYSTORE_PASSWORD` 设为相同 |

### 6.1 生成固定签名密钥（只需一次）

JDK 17 或 21 自带的 `keytool` 即可：

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -storetype PKCS12 \
  -storepass '替换为强密码' \
  -keypass '替换为强密码' \
  -alias aidailybrief \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=AI Daily Brief, OU=Personal, O=AI Daily Brief, L=Beijing, ST=Beijing, C=CN"
```

PKCS12 中 `-keypass` 与 `-storepass` 必须一致。别名可自定，但要和 `KEY_ALIAS` Secret 完全一致。  
**密钥库和密码务必离线备份**：以后所有 APK 都必须用同一把密钥签名，才能覆盖安装并保留本地收藏与缓存；密钥丢失后只能卸载重装（本地数据会清空）。

本机交付时已经生成过一套固定密钥，位于仓库外目录：

```text
C:\Users\weish\.ai-daily-brief-signing\
├─ release.jks           # 固定签名密钥库（不要提交、不要上传到公开位置）
├─ release.jks.base64    # 用来填 KEYSTORE_BASE64 Secret
├─ credentials.txt       # KEY_ALIAS / KEYSTORE_PASSWORD / KEY_PASSWORD（不要外传）
└─ keytool-list.log      # 证书信息
```

证书 SHA-256 指纹（校验 APK 是否同一把签名钥匙时使用）：

```text
F0:05:18:EE:19:43:9A:A2:FF:9F:F3:10:0C:7B:3F:04:37:C5:B3:55:46:8B:BD:60:7A:9D:31:E0:5D:11:15:2C
```

把这台机器上已生成的密钥配到 GitHub Secrets 时：`KEYSTORE_BASE64` 填 `release.jks.base64` 的全部内容；`KEY_ALIAS` 填 `aidailybrief`；两个密码填 `credentials.txt` 里的值。只需要在本地复制粘贴到 GitHub Secret 表单，不要把 `credentials.txt` 的密码贴进 Issue、代码、聊天或日志。

### 6.2 把密钥库转成 Base64

Linux：

```bash
base64 -w 0 release.jks > release.jks.b64
```

macOS：

```bash
base64 -i release.jks -o release.jks.b64
```

PowerShell（Windows）：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\release.jks")) |
  Set-Content "$PWD\release.jks.b64" -NoNewline
```

把 `release.jks.b64` 的内容复制到 GitHub Secret `KEYSTORE_BASE64`。

也可以用 GitHub CLI：

```bash
gh secret set KEYSTORE_BASE64 < release.jks.b64
gh secret set KEY_ALIAS -b aidailybrief
gh secret set KEYSTORE_PASSWORD    # 交互式输入，避免进命令历史
gh secret set KEY_PASSWORD         # 交互式输入，避免进命令历史
gh secret set DEEPSEEK_API_KEY     # 交互式输入
```

工作流解码密钥时只在 GitHub runner 的临时目录生成 `release.jks`，编译结束即销毁；密码只通过步骤级环境变量传给 Gradle，不会写进 APK、日志或数据文件。

---

## 7. 首次运行

1. 完成第 5 节推送、第 6 节 Secrets 配置。
2. 打开 GitHub 仓库 **Actions → 每日生成 AI 简报 → Run workflow**，分支选 `main`，运行。
3. 等待工作流变绿，检查提交记录里出现 `data: 更新 AI 每日简报 YYYY-MM-DD`，并生成了：
   - `data/latest.json`
   - `data/archive/YYYY-MM-DD.json`
   - `data/index.json`
4. 查看 `latest.json` 的 `date` 是否为北京时间当天；如果来源临时不可用导致候选不足，工作流会失败并保留原有数据，稍后重跑即可。
5. 之后每天北京时间约 05:17 自动运行（GitHub 定时任务可能延迟几分钟到几十分钟，一般会在 07:00 前完成）。

首次运行失败排查：

| 现象 | 处理 |
| --- | --- |
| 缺少 `DEEPSEEK_API_KEY` | 到 Settings → Secrets 确认名称大小写完全一致 |
| 模型返回 JSON 不合格或超时 | 重跑一次；必要时调小 `candidate_limit`、增加 `llm.max_retries` 或检查 DeepSeek 服务状态 |
| 全部来源失败 | 查看运行日志里的逐来源错误；GitHub 托管 runner 网络通常可访问 Hugging Face 与 Google 官方源；部分媒体源对数据中心 IP 返回 403 属于正常波动，只要其余来源有足够候选即可 |
| `validate_data.py` 失败 | 看日志中的具体字段/日期；不要手改 `latest.json` 绕过校验 |

---

## 8. 下载安装 APK

### 8.1 从 GitHub Actions 下载

1. **Actions → 构建安卓 APK → 最新一次成功运行**。
2. 页面底部 **Artifacts** 下载 `ai-daily-brief-apk-<versionCode>.zip`，解压得到 `ai-daily-brief-<versionName>-<versionCode>.apk`；压缩包里还附带 `.sha256` 校验值。
3. 把 APK 传到手机，或在手机上直接打开下载。
4. 首次安装允许“安装未知应用”（文件管理器/浏览器 → 允许安装未知应用）。
5. 安装后打开 **AI 每日简报**。安装包已经内置 `weishuiershouye/-` 的 Raw / jsDelivr / ghproxy 地址，**不需要在 App 里填写 Token 或仓库地址**。

也可以用 adb 覆盖安装（保留数据）：

```bash
adb install -r ai-daily-brief-1.0.0-1.apk
```

### 8.2 本地交付 APK

本机已构建好的签名 APK：

```text
dist/ai-daily-brief-1.0.0-1.apk
```

- 包名：`com.aidailybrief.app`
- 版本：`versionCode=1`，`versionName=1.0.0`
- 最低 / 目标：`minSdk=26`，`targetSdk=37`
- 内置仓库：`weishuiershouye/-`，分支 `main`
- v2 签名证书 SHA-256：`f00518ee19439aa2ff9ff3100c7b3f0437c5b355468bbd607a9d31e05d11152c`
- SHA-256（文件）：见 `dist/ai-daily-brief-1.0.0-1.apk.sha256`

### 8.3 首次打开与权限

- 首次启动会在 Android 13+ 请求 **通知权限**（`POST_NOTIFICATIONS`）；建议允许，否则每日提醒只会注册但不会展示通知。
- 打开或修改提醒后，App 用 `AlarmManager.canScheduleExactAlarms()` 检查 **精确闹钟权限**（`SCHEDULE_EXACT_ALARM`）：
  - 已授权：用 `setExactAndAllowWhileIdle` 精确提醒；
  - 未授权：引导到系统“闹钟和提醒”授权页，同时自动降级为 `setAndAllowWhileIdle` 非精确提醒（系统可能延后），并在设置页显示状态。
- 重启手机、覆盖安装更新 App、修改系统时间/时区、修改提醒时间后都会重新注册下一次闹钟；每天触发后会预约下一天。
- 默认提醒时间 **每天 07:00**，在设置页用时间选择器修改；可关闭提醒。

---

## 9. HyperOS 保活引导

设置页提供四步引导；跳转失败时自动打开应用详情页并显示文字步骤：

1. **省电策略设为无限制**：系统设置 → 应用设置 → 应用管理 → 每日简报（AI 每日简报）→ 省电策略 → 无限制。
2. **允许自启动**：应用信息 → 自启动（或在手机管家 → 应用管理 → 自启动中打开）。
3. **允许通知**：应用信息 → 通知管理 → 允许通知；如需锁屏提醒可再打开锁屏通知。
4. **允许闹钟和提醒**：系统设置 → 应用设置 → 特殊权限设置 → 闹钟和提醒 → 允许“AI 每日简报”。

不同 HyperOS 版本文案和路径略有差异；如果某个按钮无法跳到对应页面，请按 App 设置页中的文字步骤手动进入。国内 ROM 还会因“省电策略/自启动/后台清理”杀掉后台，建议同时：
- 最近任务界面下拉 App 卡片加锁；
- 不要在每次使用后手动强行停止 App（强停后系统会清掉已注册的闹钟，直到下次打开或相关系统广播）。

---

## 10. 安卓端配置与源码说明

### 10.1 数据源与旧缓存处理

- 默认自动顺序：
  1. `https://raw.githubusercontent.com/<owner>/<repo>/<branch>/data/latest.json`
  2. `https://fastly.jsdelivr.net/gh/<owner>/<repo>@<branch>/data/latest.json`
  3. `https://ghproxy.net/<GitHub Raw 完整地址>`（代理前缀可用 `-PBRIEF_GHPROXY_BASE=...` 重打包替换）
- 设置页可手动切换为仅 GitHub Raw、仅 jsDelivr、仅 ghproxy，或 **自定义 JSON URL**。
- 自动模式与各单一模式下，都会检查解析后的 `date`：早于北京时间今天，就记录原因并尝试下一个地址；如果所有地址返回的都是旧数据，取日期最新的一份展示，并在今日页标注数据日期与“非今日”提示；同时写入本地缓存。
- 没有网络或所有地址失败时，回退到 Room 缓存（只读最近成功同步的简报与历史），界面通过 Snackbar/提示说明是离线缓存。
- 自定义 URL 必须以 `http://` 或 `https://` 开头且含主机名；只有不带查询参数且以 `/latest.json` 结尾时，才能自动推导同目录的 `index.json` 和 `archive/<date>.json`，否则历史目录按钮会提示不支持。
- 历史回看：先取 `index.json` 列出日期，点选日期再取 `archive/<date>.json`；拉到的归档会缓存到 Room。时间切换只影响下次联网刷新，离线时继续可读缓存。
- 网络层使用 OkHttp + kotlinx.serialization；数据进入 Repository 前会经过与脚本同构的字段校验（schema_version、日期、条数、枚举、长度、链接、id 格式等）。

### 10.2 工具链与版本（已查证）

| 组件 | 版本 |
| --- | --- |
| Gradle wrapper | 9.9.4 |
| Android Gradle Plugin | 9.5.3（内置 Kotlin，不再应用 `kotlin-android` 插件） |
| Kotlin | 2.5.0 |
| KSP | 2.3.16 |
| Compose BOM | 2026.12.00（Compose 1.13.1） |
| Activity Compose | 1.13.1 |
| Lifecycle | 2.11.1 |
| Room | 2.8.5 |
| OkHttp | 5.5.1 |
| kotlinx.serialization | 1.13.0 |
| kotlinx.coroutines | 1.11.0 |
| JDK | 21（Temurin） |
| compileSdk | 37.2（Compose 1.13.x 要求至少 37.1） |
| targetSdk / minSdk | 37 / 26 |
| Build Tools | 37.0.0 |

### 10.3 本地构建

需要 JDK 21、Android SDK（`platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`）。在 `android/` 目录：

```bash
# 调试包 + 单元测试
./gradlew --no-daemon --console=plain testDebugUnitTest assembleDebug
```

Release 构建需要签名环境变量：`BRIEF_KEYSTORE_PATH`、`BRIEF_KEYSTORE_PASSWORD`、`BRIEF_KEY_ALIAS`、`BRIEF_KEY_PASSWORD`；可选 Gradle 参数：`BRIEF_REPO_OWNER`、`BRIEF_REPO_NAME`、`BRIEF_REPO_BRANCH`、`BRIEF_VERSION_CODE`、`BRIEF_VERSION_NAME`、`BRIEF_GHPROXY_BASE`。

PowerShell 示例（密码只放环境变量，不要写进仓库文件）：

```powershell
cd android
$env:JAVA_HOME = "C:\Android\jdk-21"
$env:BRIEF_KEYSTORE_PATH = "C:\keys\release.jks"
$env:BRIEF_KEYSTORE_PASSWORD = Read-Host "KEYSTORE_PASSWORD"
$env:BRIEF_KEY_ALIAS = "aidailybrief"
$env:BRIEF_KEY_PASSWORD = Read-Host "KEY_PASSWORD"

.\gradlew.bat --no-daemon --console=plain `
  "-PBRIEF_VERSION_CODE=2" `
  "-PBRIEF_VERSION_NAME=1.0.2" `
  "-PBRIEF_REPO_OWNER=weishuiershouye" `
  "-PBRIEF_REPO_NAME=-" `
  "-PBRIEF_REPO_BRANCH=main" `
  testDebugUnitTest assembleRelease
```

产物位于 `android/app/build/outputs/apk/release/app-release.apk`。  
本地配置里 `android/local.properties` 的 `sdk.dir` 不入库；CI 由 `android-actions/setup-android` 提供 SDK。

### 10.4 打包工作流 `.github/workflows/build-apk.yml`

- 触发：`workflow_dispatch` 手动触发，或推送到 `main` 且改动不在 `data/**`（`paths-ignore: data/**`）。只改数据不会触发打包。
- 运行环境：`ubuntu-latest` + JDK 21 + Android SDK 命令行工具；安装 `platforms;android-37.2`、`build-tools;37.0.0`、`platform-tools`。
- 从 Secrets 解码固定 keystore 到 runner 临时目录；运行 `testDebugUnitTest assembleRelease`。
- `versionCode = github.run_number`、`versionName = 1.0.<run_number>`（每次运行递增，保证可覆盖升级）。
- `apksigner verify --verbose --print-certs` 校验签名，输出 SHA-256，上传 Artifact `ai-daily-brief-apk-<run_number>`（保留 90 天）。
- 固定签名 + 递增 versionCode，才能在旧版本上直接覆盖安装并保留 Room 中的收藏和历史缓存。**不要随意更换 keystore**。

---

## 11. 常见问题（FAQ）

**Q1：安装 APK 后提示“当前安装包仍使用占位仓库名”？**  
说明打包时没有传入真实 `BRIEF_REPO_OWNER`。当前交付包已传入 `weishuiershouye/-`。若你自己重新打包，务必带 `-PBRIEF_REPO_OWNER=<owner> -PBRIEF_REPO_NAME=<repo> -PBRIEF_REPO_BRANCH=main`；或者直接在设置页选择“自定义 JSON 地址”，填入 `https://raw.githubusercontent.com/<owner>/<repo>/main/data/latest.json`。

**Q2：App 显示“暂无简报”或刷新失败？**  
先确认 GitHub Actions 的“每日生成 AI 简报”至少成功运行过一次，并且远端存在 `data/latest.json`；首次运行前仓库里没有数据文件是正常的。再检查手机网络是否能访问 `raw.githubusercontent.com`；国内网络如果访问不了 Raw，可在设置页切换到 jsDelivr 或 ghproxy，或使用自定义镜像 JSON 地址。

**Q3：每次刷新都提示数据不是今天？**  
App 按北京时间判断“今天”。GitHub 定时任务在北京时间 05:17 启动，但 GitHub 的 cron 可能延迟；如果北京时间当天的新数据还没生成，App 会继续尝试其它地址，若全部地址都只有旧数据，就展示日期最新的一份并标明日期。可手动触发数据工作流，或在设置页修改提醒时间稍晚一些（例如 07:30）。jsDelivr/代理也可能缓存旧文件，同样由 App 自动尝试下一个地址处理。

**Q4：新 APK 不能覆盖安装，提示“应用未安装/签名不一致”？**  
本项目和 CI 必须使用同一套 keystore（同一个 `KEYSTORE_BASE64`）。如果之前装的是用别的签名打的测试包，先卸载旧包再装（会清空本机收藏），之后所有升级都保持同一把钥匙即可覆盖安装。

**Q5：没有收到每日通知？**  
依次检查：设置页通知权限是否允许；精确闹钟权限状态；HyperOS 省电策略设为“无限制”、允许自启动、允许通知、允许闹钟和提醒；最近任务是否手动强停过 App。未授予精确闹钟权限时是**非精确提醒**，系统可能延后到 07:00 之后。真机通知与各跳转页面需要在目标手机上实测。

**Q6：`DEEPSEEK_API_KEY` 会不会被放进 APK 或数据？**  
不会。Key 只存在 GitHub Secrets，只在数据工作流调用 DeepSeek 的步骤里以环境变量注入 Python 进程；安卓工程不读取该变量，数据文件只保存来源统计和模型名。日志与错误信息会对 Key 做脱敏。工作流不提交任何密钥文件；`*.jks`、密码文件不会入库。

**Q7：DeepSeek 调用返回内容不合格怎么办？**  
`scripts/daily_brief/summarizer.py` 会校验 JSON 结构、items 数量 5~10、分类枚举、候选 id 是否存在、是否有重复、标题/摘要长度、摘要是否有原文依据等，不合格会重试；仍不合格时整次生成失败、退出非零，原有 `latest.json` 保留。请查看 Actions 日志中的具体原因，必要时调整 `config/sources.json` 里的模型名、重试次数或 `candidate_limit`。

**Q8：可以增加或删除来源吗？**  
可以，编辑 `config/sources.json` 的 `sources` 数组，保持字段符合 `schema/sources.schema.json`，`type` 可选 `feed`、`html_links`、`github_trending`、`hf_models`、`hf_papers`。单个来源失败不影响其它来源；新增类型需要同步扩展 `scripts/daily_brief/fetchers.py`。

**Q9：如何修改每日精选数量或模型？**  
修改 `config/sources.json`：`min_items`/`max_items`（目前 5~10，校验同样要求 5~10）、`llm.model`（默认 `deepseek-flash`）、`llm.max_retries`、`llm.max_tokens`。不要改回已停用的 `deepseek-chat`。

**Q10：收藏和历史保存在哪里？会随云端数据更新被覆盖吗？**  
收藏保存在手机本地 Room 数据库中（按资讯 `id` 记录），不写入公开仓库；历史简报缓存也在本地，同时每日工作流会保留 `data/archive/`。只要不卸载 App 且签名一致覆盖安装，收藏会保留；卸载或清除应用数据会丢失。

**Q11：为什么 CI 里用 `./gradlew`，本地用系统 Gradle？**  
工程带 Gradle wrapper 9.9.4；CI 使用 `./gradlew`。本机可直接用已安装的 Gradle 9.9.4 或 wrapper。首次运行 wrapper 会从 `services.gradle.org` 下载发行包，网络受限时可能需要配置代理；本机若 wrapper 下载失败，可先用 `C:\Android\gradle-9.9.4\bin\gradle.bat` 构建。

**Q12：APK 与数据仓库是什么关系？**  
APK 只内置仓库地址字符串，不内置任何新闻数据或 API Key；每次刷新都通过 HTTPS 读取仓库公开 `data/` 文件。因此数据工作流更新后无需重新安装 APK，App 刷新即可看到新简报。

---

## 12. 验证范围与已知限制

本地已实测：

- Python 单元测试 44 个全部通过（含抓取解析、模型返回校验/重试、保留旧 `latest.json`、北京时间日期、归档索引等路径）。
- 在开发机网络下实时探测 15 个来源：10 个成功、共 176 条候选；5 个失败（Google AI / DeepMind 的 SSL 握手失败、Hugging Face 直连超时、Crunchbase HTTP 403、其余来源正常），失败均按设计记录并跳过。该结果只代表开发机当时网络，云 runner 的可用来源可能不同。
- 安卓单元测试 12 个全部通过；`assembleDebug` 与带固定签名的 `assembleRelease` 构建成功。
- 交付 APK 已通过 `apksigner verify --verbose --print-certs`（APK Signature Scheme v2）和 `zipalign` 校验；版本、权限、ABI、内置仓库地址已从产物中核对；APK 与源码中未发现 API Key 或密码明文标记。
- `.github/workflows/*.yml` 已通过 YAML 解析，所有 `uses:` 版本均经 GitHub API 确认存在。

未在真实环境验证、需要你首次配置后确认：

- 使用真实 `DEEPSEEK_API_KEY` 调用 DeepSeek 生成简报（开发环境无用户 Key）。
- GitHub Actions 上的实际运行、定时触发延迟、自动提交推送与 Artifact 上传流程。
- 小米 Turbo 4 / HyperOS 真机上的安装、通知展示、精确/非精确闹钟、开机/升级后重排、省电策略/自启动/通知权限各跳转页面。
- 真机 Room 数据库运行时、离线缓存与跨版本覆盖安装。

这些部分代码已完整实现并通过编译/单测级校验，但“能否在真机上按预期工作”以实际设备与 Actions 运行结果为准。
