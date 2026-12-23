# Legado Standalone Web Server

[![CI](https://github.com/StarGazer114/legado-web-server/actions/workflows/ci.yml/badge.svg)](https://github.com/StarGazer114/legado-web-server/actions/workflows/ci.yml)
[![Docker GHCR](https://github.com/StarGazer114/legado-web-server/actions/workflows/docker-publish.yml/badge.svg)](https://github.com/StarGazer114/legado-web-server/actions/workflows/docker-publish.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

将 [`HapeLee/legado-with-MD3`](https://github.com/HapeLee/legado-with-MD3)（衍生自 [`gedoor/legado`](https://github.com/gedoor/legado)）内置的 Ktor Web 服务、完整书源规则引擎（CSS / XPath / JSONPath / Regex / Rhino JS 沙箱）、本地电子书解析引擎（TXT / EPUB / UMD / MOBI / AZW3 / Markdown）与语义化阅读核心独立剥离为**纯 JVM 服务端**，配备全新 **Material Design 3** 网页端，支持与 Android 原版 **Legado / Legado-MD3** 零魔改双向同步书架、阅读进度与阅读时长。

---

## 核心特性

### 1. 与原版 Android Legado / Legado-MD3 零魔改双向同步
- **模式 A（内置 WebDAV 服务端，推荐）**：原生提供 RFC 4918 WebDAV 服务（`/dav/`，Basic Auth），手机端 Legado 直接连接本服务即可实时同步 `bookProgress/<书名>_<作者>.json`，上传 `backup*.zip` 时自动无损合并书架、书源、订阅源、净化规则与阅读记录，且绝不回滚更新的进度与本地封面。
- **模式 B（对接外部 WebDAV）**：支持坚果云、Alist / OpenList、Nextcloud 等外部网盘，可按开关控制：
  - 定时/手动双向同步单书进度；
  - 自动监测并增量拉取手机端最新 `backup*.zip` 合并新增书架书籍；
  - 幂等双向合并阅读时长统计（`readRecord`、`readRecordDetail`、`readRecordSession`）。
- **UTF-16 段落级精确进度对齐**：完整移植 `ReaderChapterSourceParser` + `format=semantic` 接口，网页端与 Android 端共用 `durChapterPos` 字符偏移坐标系。

### 2. 服务端自动缓存 + 浏览器本地离线双层加速
- **服务端自动后台缓存**：通过全网搜书、发现页加入书架或 WebDAV 同步新增在线书后，后台自动按当前阅读位置向后并发抓取章节与封面并原子落盘（遇书源限速自动降为串行，刷新目录自动补齐新章），浏览器请求直出缓存并附带 `X-Legado-Cache: HIT`。
- **浏览器本地离线缓存（IndexedDB + Service Worker）**：
  - 后端提供 Gzip 压缩分片接口 `GET /api/server/cache/bundle`，百章书籍仅需数次请求即可完整落盘至浏览器 IndexedDB；
  - 支持开启「打开书籍时自动同步服务端缓存到本机」或一键手动离线（同时支持在线书与本地/WebDAV 电子书）；
  - 弱网/断网可直接阅读本机已缓存章节，离线阅读进度自动暂存并在联网后自动回传服务端；
  - 封面、自定义字体与自托管霞鹜文楷 `.woff2` 分片由 IndexedDB + Service Worker 双重持久化缓存。

### 3. 全新 MD3 网页端体验
- **首页仪表盘（复刻 `legado-with-MD3`）**：支持 **3D 等距立体书架（Dimensional Bookshelf）** / 斜角封面画廊切换、最近阅读卡片堆叠、阅读统计与每日目标半圆仪表盘。
- **原版发现页移植（`/explore`）**：支持书源列表展开模式与直接内容浏览模式一键切换，完整兼容经典 `标题::URL`、JSON `ExploreKind[]` 弹性排版与 `@js:` / `<js>` 动态发现规则，内置源内搜索与书源防盗链封面代理。
- **沉浸式阅读器**：
  - 内置自托管 **霞鹜文楷屏幕版（LXGW WenKai Screen）**，支持放入 `./data/fonts/` 自动加载自定义 `.woff2 / .ttf / .otf` 字体；
  - 6 套护眼主题（宣纸白、古籍米、竹韵青、淡云灰、松烟夜、墨玉黑）+ 宣纸微纹 + 自定义配色 WCAG 对比度校验；
  - **单栏无限续载** & **宽屏双栏翻页**两种布局，支持封面 Monet 动态取色、桌面自动淡隐悬浮工具栏、移动端三区轻触菜单及快捷键（`←` / `→` / `Space` / `T` / `S` / `D` / `F` / `Esc`）。
- **一站式管理**：同端口 WebSocket 全网搜书 & 书源/订阅源实时调试、正则替换净化规则测试、Web UI 在线修改管理员密码（PBKDF2 加盐哈希，同步作用于网页登录与内置 WebDAV）。

### 4. 安全与部署友好
- 单端口（默认 `1122`）统一承载 HTTP REST、WebDAV `/dav/` 与 WebSocket，天然适配 Nginx / Caddy / Cloudflare Tunnel 等反代。
- 加固版 Rhino JS 沙箱（`RhinoClassShutter`），默认拦截 `Runtime`、`ProcessBuilder`、`java.io.File`、`java.sql`、`io.ktor` 及服务端内部包，保留书源常用加密工具兼容。

---

## 快速部署（Docker）

### 方式一：直接拉取预构建多架构镜像（推荐，无需编译）

支持 `linux/amd64`（x86 服务器）与 `linux/arm64`（树莓派 / ARM VPS / NAS），镜像由 GitHub Actions 自动构建发布至 GHCR：

```bash
mkdir -p legado-web-server && cd legado-web-server
curl -fsSLO https://raw.githubusercontent.com/StarGazer114/legado-web-server/main/docker-compose.yml
curl -fsSL https://raw.githubusercontent.com/StarGazer114/legado-web-server/main/.env.example -o .env
# 请务必编辑 .env 修改 AUTH_PASSWORD 为强密码
docker compose up -d
```

或者使用单行 `docker run`：

```bash
docker run -d \
  --name legado-web-server \
  --restart unless-stopped \
  -p 1122:1122 \
  -e AUTH_USERNAME=admin \
  -e AUTH_PASSWORD=change-me-strong-password \
  -e TZ=Asia/Shanghai \
  -v "$(pwd)/data:/data" \
  ghcr.io/stargazer114/legado-web-server:latest
```

后续更新版本只需：

```bash
docker compose pull && docker compose up -d
```

### 方式二：本地从源码构建

```bash
git clone https://github.com/StarGazer114/legado-web-server.git
cd legado-web-server
cp .env.example .env
# 请务必修改 .env 中的 AUTH_PASSWORD 为强密码
docker compose -f docker-compose.yml -f docker-compose.build.yml up -d --build
```

启动后访问 `http://<服务器IP>:1122`（默认账号 `admin`，密码为 `.env` 中的 `AUTH_PASSWORD`）。

---

## 环境变量说明

完整模板见 [`.env.example`](.env.example)：

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_PORT` | `1122` | 宿主机映射端口 |
| `AUTH_ENABLED` | `true` | 是否启用登录鉴权（公网部署强烈建议开启） |
| `AUTH_USERNAME` | `admin` | 初始管理员账号（同时作为内置 WebDAV 账号） |
| `AUTH_PASSWORD` | `legado123` | 初始管理员密码（可在设置页在线修改并持久化） |
| `AUTH_RESET_PASSWORD` | `false` | 忘记在网页修改的密码时设为 `true` 启动一次即可重置为 `AUTH_PASSWORD` |
| `AUTH_TOKEN_SECRET` | 自动生成 | 可选固定 HMAC 密钥（≥ 32 位），留空则自动生成并保存在 `/data/.auth_secret` |
| `WEBDAV_SERVER_ENABLED` | `true` | 是否开启内置 WebDAV 服务端（`/dav/`） |
| `WEBDAV_AUTO_IMPORT_BACKUP` | `true` | 内置 WebDAV 收到手机上传的 `backup*.zip` 时是否自动导入合并 |
| `WEBDAV_DEFAULT_DIR` | `legado` | WebDAV 默认备份子目录 |
| `EXT_WEBDAV_URL` | 空 | 外部 WebDAV 地址（如坚果云、Alist 等，也可在网页设置） |
| `EXT_WEBDAV_ACCOUNT` / `PASSWORD` | 空 | 外部 WebDAV 账号与应用密码 |
| `EXT_WEBDAV_DIR` | `legado` | 外部 WebDAV 目录 |
| `EXT_WEBDAV_SYNC_PROGRESS` | `true` | 是否双向同步单书阅读进度 |
| `EXT_WEBDAV_SYNC_PROGRESS_PLUS` | `true` | 是否启用进度增强模式 |
| `EXT_WEBDAV_AUTO_SYNC_BACKUP` | `true` | 是否自动监测外部网盘新备份包合并书架 |
| `EXT_WEBDAV_AUTO_SYNC_READ_RECORD` | `true` | 是否双向同步阅读时长统计（`readRecord`） |
| `EXT_WEBDAV_SYNC_INTERVAL_SEC` | `300` | 外部 WebDAV 定时同步周期（秒，最低 30） |
| `TZ` | `Asia/Shanghai` | 容器时区 |

---

## Android Legado / Legado-MD3 同步配置

### 推荐：连接内置 WebDAV（无需第三方网盘）

1. 打开手机端 Legado / Legado-MD3 → **我的 → 备份与恢复 → WebDAV 设置**。
2. 填写参数：
   - **WebDAV 地址**：`http://<服务器IP>:1122/dav/`（配置 HTTPS 反代后填 `https://your.domain/dav/`）
   - **WebDAV 账号**：服务器登录账号（默认 `admin`）
   - **WebDAV 密码**：服务器登录密码
   - **WebDAV 子目录**：`legado`（需与 `WEBDAV_DEFAULT_DIR` 一致）
3. 开启 **同步阅读进度**（推荐同时开启 **进度增强**）。
4. 在 App 中点击一次 **备份**：服务端收到 `backup*.zip` 后会自动导入书架、书源、订阅源、替换规则与阅读时长。
5. 此后在手机或浏览器阅读任意书籍，双方即可自动双向同步进度。

### 备选：使用坚果云 / Alist / Nextcloud

在网页端进入 **设置 → 同步与本地传书** 填写外部 WebDAV 配置并保存，同时可在 **设置 → 数据与同步** 按需开关「自动拉取外部 WebDAV 备份同步书架」和「同步阅读时长统计（readRecord）」。

---

## 添加自定义阅读字体

将 `.woff2` / `.woff` / `.ttf` / `.otf` 字体文件复制到宿主机的 `./data/fonts/` 目录，刷新网页即可在阅读设置面板直接选用。

---

## 命令行维护工具

支持通过容器命令行对指定在线书执行服务端全本缓存：

```bash
docker compose stop legado-web
docker compose run --rm --no-deps legado-web --cache-book "书名或bookUrl"
docker compose up -d
```

---

## 反向代理参考配置（HTTPS + WebDAV + WebSocket）

### Nginx / OpenResty

```nginx
server {
    listen 443 ssl http2;
    server_name read.example.com;

    client_max_body_size 200m;

    location / {
        proxy_pass http://127.0.0.1:1122;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # WebSocket 支持（全网搜书 & 书源调试）
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";

        # WebDAV Destination 头重写（HTTPS -> HTTP）
        set $dest $http_destination;
        if ($http_destination ~ "^https://(.+)") {
            set $dest http://$1;
        }
        proxy_set_header Destination $dest;
    }
}
```

### Caddy

```caddy
read.example.com {
    reverse_proxy 127.0.0.1:1122
}
```

---

## 项目结构与本地开发

```text
.
├── core-rhino/          # 移植与沙箱加固的 Mozilla Rhino JS 引擎
├── core-book/           # 本地电子书解析核心（EPUB / UMD / MOBI / AZW3）
├── server/              # 纯 JVM Ktor 服务端（SQLite/Exposed、书源规则、WebDAV、缓存、REST/WS API）
├── frontend/            # Vue 3 + TypeScript + Vite + Pinia MD3 前端（含 IndexedDB 离线缓存 & SW）
├── Dockerfile           # 三阶段构建（Node 22 + Gradle 8/JDK 21 + Alpine JRE 21）
└── docker-compose.yml
```

### 本地运行测试

```bash
# 后端 JUnit 5 测试（需要 JDK 21 & Gradle 8）
gradle :server:test --no-daemon

# 前端单元测试 + TypeScript 校验 + 生产构建（需要 Node 22 & pnpm）
cd frontend && pnpm install --frozen-lockfile && pnpm build
```

---

## 致谢与开源协议

本项目基于以下优秀开源项目进行独立服务端剥离、跨平台移植与界面重构（2026 年修改）：

- [gedoor/legado](https://github.com/gedoor/legado) — 阅读 3.0 原项目
- [HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) — Material Design 3 改造与语义化阅读器核心来源
- [lxgw/LxgwWenKai](https://github.com/lxgw/LxgwWenKai) — 霞鹜文楷字体

本项目延续上游协议，采用 **GNU General Public License v3.0 (GPL-3.0)** 开源，完整条款见 [`LICENSE`](LICENSE)。本项目不内置任何书源与侵权内容，仅供个人学习与合法自托管阅读使用。
