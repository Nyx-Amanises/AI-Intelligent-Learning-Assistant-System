# 星阅 · AI 智能学习助手系统

中文 | [English](README.en.md)

> 一个面向自由学习与课程复习的全栈 AI 学习系统，围绕「**学习资料库阅读 → 个人资料解析与向量化 → BM25+RRF 混合 RAG 检索 → AI 总结/出题 → 在线练习与错题复盘 → 语雀风个人笔记 → Agent 工具调用 → 检索与生成双维评测**」构建完整学习闭环。
> 适合作为 **毕业设计、AI 应用实战、RAG 工程化、Agent 工具编排与全栈部署** 的参考案例。

![星阅 AI 智能学习助手系统 Social Preview](docs/images/social-preview.png)

## 项目亮点

- **开箱即用的学习资料库与沉浸式 PDF 阅读器**：内置 500+ 大学与计算机开放课程教材（竖版书封网格、学科筛选、收藏与浏览量统计），支持 PDF 连续滚动虚拟缓存、目录跳转、原版/重排切换、划词问 AI 及一键记笔记；托管文件严格按发布状态（`PUBLISHED` / `DRAFT` / `WITHDRAWN`）鉴权。
- **工程化 RAG 与双维度评测体系**：基于 Qdrant + Okapi BM25，支持 **文本检索、纯向量检索、向量+词面重排、BM25+RRF 混合检索** 四种策略与**跨资料联合检索**；内置异步化 RAG 评测台，支持 **Hit@K / Recall@K / MRR、无答案负样本依据不足提示率、类 RAGAs 生成端抽检（忠实度/相关性/引用支持/拒答率）**，以及 2–3 次实验对比柱状图和 Markdown/CSV 一键导出。
- **多模态 OCR 与资料驱动闭环**：支持 PDF / DOCX / TXT / MD 解析与可调字符窗口分块，遇到无文字层扫描 PDF 或拍照题目时自动调用多模态视觉大模型进行 OCR 兜底提取；串联 AI 总结、题集生成、在线作答、客观题自动判分、简答题 AI 辅助批改、错题沉淀与知识点掌握度分析。
- **Agent 学习助手与语雀风三栏笔记**：支持 SSE 流式输出、多轮上下文记忆、结构化反问卡片（单选/多选）、动态交互卡片（随堂小测/步骤条/资源导入/快捷导航）以及 20 个受控业务工具；内置三栏全屏富文本笔记工作台（Tiptap + 图片上传 + 冲突检测 + AI 帮写浮层）。
- **零配置体验与企业级安全治理**：普通用户免配置直接使用（支持账号/邮箱双模式登录、免密邮箱验证码登录注册、OAuth 第三方登录）；管理员集中维护多套模型/API Key 档案、全站真实 AI 用量与费用看板、用户启停/强制下线以及 13 类全站安全审计日志。

## 在线演示与仓库

- 在线访问：[https://8.137.192.55](https://8.137.192.55)
- GitHub 仓库：[https://github.com/Nyx-Amanises/AI-Intelligent-Learning-Assistant-System](https://github.com/Nyx-Amanises/AI-Intelligent-Learning-Assistant-System)

> 请注册普通用户体验完整学习流程；公开演示账号仅限 `USER` 角色，模型密钥与系统管理仅由管理员集中维护，普通用户零配置即可使用 AI 能力。

线上环境通过 **GitHub Actions + 阿里云 ECS + Nginx + systemd** 自动部署（见 [`.github/workflows/deploy-ecs.yml`](.github/workflows/deploy-ecs.yml)）。

## 联系方式

如有问题或建议，欢迎发送邮件至：`3111471949@qq.com`
> 注：广告、推广信息恕不回复，邮件请备注「AI学习系统+来意」。

## 项目截图

| 星阅欢迎与登录入口 | 学习资料库（竖版书封与多学科检索） |
| --- | --- |
| ![欢迎页](docs/images/login.png) | ![学习资料库](docs/images/home.png) |

| 沉浸式 PDF 教材阅读器 | Agent 学习助手 |
| --- | --- |
| ![PDF 阅读器](docs/images/reader.png) | ![Agent 学习助手](docs/images/agent.png) |

| 个人资料库管理 | RAG 检索与生成评测 |
| --- | --- |
| ![资料管理](docs/images/materials.png) | ![RAG 评测](docs/images/rag-eval.png) |

| 学习分析与掌握度 | 管理员 AI 用量分析中心 |
| --- | --- |
| ![学习分析](docs/images/analytics.png) | ![AI 用量分析](docs/images/ai-config.png) |

| 管理员用户治理与安全审计后台 | |
| --- | --- |
| ![用户与安全后台](docs/images/admin-security.png) | |

## 核心能力

### 1. 学习资料库与个人资料闭环

- **公共学习资料库**：按计算机、人工智能、高数、线代、概率、大学物理、英语等 20+ 学科浏览托管开放教材与外部官方入口，记录来源与许可（详见[学习资源目录](docs/learning-resource-catalog.md)）；管理员可上传 PDF/TXT/MD 教材并自动提取首页封面与页数，托管文件按发布状态严格鉴权（草稿/下架仅管理员可预览且禁止公共缓存）。
- **个人资料解析与多模态 OCR**：支持 PDF / DOCX / TXT / MD 上传解析与网页抓取导入。TXT 优先 UTF-8 并兼容 GBK / GB18030；遇到无文字层的扫描 PDF 或图片资料，在配置真实视觉模型时自动渲染前 8 页执行多模态 OCR 兜底提取（未配置时清晰提示失败原因，不伪标成功）。
- **可调分块与版本追溯**：支持自定义 200–4000 字符窗口与 0–500 字符重叠重新分块，保留 PDF 页码与章节定位并计算原文内容指纹，重新分块后自动失效旧向量索引。
- **总结、出题、在线练习与错题复盘**：基于资料异步生成标准总结/复习提纲/考试重点以及单选、多选、判断、简答题；简答题支持 5000 字符作答与 AI 辅助批改；自动归集错题并按知识点聚合掌握度与练习趋势。
- **语雀风个人笔记**：三栏全屏富文本工作台（笔记本分类、置顶、关键词搜索、图片隔离上传、乐观锁保存冲突提示、划词/AI 帮写浮层），支持从资料、教材、题目或练习一键创建溯源笔记。

### 2. 工程化 RAG 检索与双维评测

- **四种检索策略与跨资料联合检索**：
  - `TEXT`：数据库词面文本检索；
  - `VECTOR_ONLY`：Qdrant 纯稠密向量语义召回；
  - `VECTOR_RERANK`：向量召回 + 词面精确重排；
  - `HYBRID_RRF`：Qdrant 向量召回 + Okapi BM25（`k1=1.5, b=0.75`）两路倒数排名融合（RRF，`k=60`）。
  - 支持单资料检索与**跨多份/全部个人资料联合检索**（`/api/rag/retrieve-preview`），每条命中结果独立标注资料标题、页码与章节出处；向量链路异常或模型不一致时自动带原因降级为文本检索。
- **异步化评测引擎与可比性保障**：
  - 评测提交采用“短事务快照建单（立即释放行锁）→ 后台有界线程池非事务逐样本评测 → 短事务指标汇总”三段式架构，前端实时轮询进度，服务重启自动回收中断任务；
  - 每次运行持久化参数、资料与样本 SHA-256 指纹快照及逐样本召回证据，支持 2–3 次运行并排对比（含分组对比柱状图、可比性自动判定，以及一键复制/导出 Markdown 与 CSV 实验报告）。
- **无答案负样本与类 RAGAs 生成端抽检**：
  - 支持录入 `answerable = false` 无答案负样本（不计入有答案指标），单独统计**依据不足提示触发率**；
  - 支持对已完成评测运行一键执行**生成端质量抽检**，评估 **忠实度（Faithfulness）、回答相关性（Answer Relevance）、引用支持度（Citation Support）与无答案正确拒答率**；
  - 支持批量导入 CMRC2018 中文阅读理解数据集开展大规模检索验证。

### 3. Agent 学习助手

- 支持通用学习问答与指定资料 RAG 溯源问答（引用角标 `[1][2]` 与参考来源一一对应），全链路 SSE 流式输出。
- 具备有限多轮会话记忆（最多携带最近 10 轮 / 24000 字符，失败回答不污染上下文）和个人学习偏好记忆。
- 支持受控工具调用（资料搜索、章节目录、RAG 检索、练习复盘、错题分析、个人笔记读写、资源库推荐导入、每日打卡、安全页面跳转等）以及高危操作安全边界拦截；涉及总结/出题等耗时生成任务前先呈现待确认参数卡片，确认后派发异步任务。
- 支持结构化反问卡片（单选/多选）与动态 UI 卡片（随堂小测 `ui:quiz`、分步路线 `ui:steps`、概念对比 `ui:cards`）。

### 4. 管理员控制台与安全治理

- **集中式 AI 配置与全站用量看板（仅管理员）**：Chat 与 Embedding 模型独立配置，支持多套模型/API Key 档案随时切换与连通性测试（兼容 OpenAI / DeepSeek / 豆包 Ark 等，密钥加密落库并首尾脱敏展示）；实时监控全站请求量、Token 吞吐、预估成本及分页调用日志；支持 Mock 演示模式并持久化记录每条生成内容的来源标识。
- **用户治理与安全审计日志（仅管理员）**：支持按关键词/角色/状态分页检索注册用户、启停账号（禁止禁用本人及最后一名管理员，禁用同步吊销历史 JWT）、强制全端下线；全站 13 类关键安全事件（登录成败/锁定、改密/重置、限流拦截、AI 全局配置变更、用户治理操作等）自动落库并支持多维检索。
- **异步任务中心**：AI 总结、AI 出题、简答题判分、资料向量化统一进入有界线程池队列，支持进度追踪、失败重试、重新派发与服务重启自动回收。

## 技术栈

| 层级 | 技术 |
| --- | --- |
| 前端 | Vue 3, TypeScript, Vite, Pinia, Vue Router, Element Plus, Axios, Tiptap, PDF.js |
| 后端 | Spring Boot 3.3, Java 17, MyBatis Plus, Flyway, JWT, Bean Validation, PDFBox, Apache POI |
| 存储与缓存 | MySQL 8, Redis（限流、验证码、登录防爆破与任务缓存） |
| RAG 与检索 | Qdrant, Embedding API, Okapi BM25 + RRF 混合检索, Hit@K / Recall@K / MRR & 类 RAGAs 抽检 |
| AI 能力 | OpenAI-compatible Chat / Vision OCR API, SSE 流式输出, Function Calling, Mock 演示模式 |
| 部署与 CI | Docker Compose, Nginx, systemd, GitHub Actions（自动测试 + 阿里云 ECS 自动部署） |

## 目录结构

```text
AI-Intelligent-Learning-Assistant-System
├─ backend/                  # Spring Boot 3.3 后端
│  ├─ src/main/java/          # 分层业务代码（Controller / Service / Mapper / RAG / Agent）
│  ├─ src/main/resources/     # 配置与 Flyway 迁移脚本（V1 ~ V44）
│  └─ Dockerfile
├─ frontend/                 # Vue 3 + TypeScript 前端
│  ├─ src/api/                # 模块化 API 封装
│  ├─ src/components/         # 通用组件（PDF 阅读器、笔记编辑器、RAG 评测、管理后台等）
│  ├─ src/views/              # 页面视图
│  └─ Dockerfile
├─ .github/workflows/        # CI（Maven + Vitest + ESLint）与阿里云 ECS 自动部署工作流
├─ docker/mysql/init/        # MySQL 容器初始化脚本
├─ docs/                     # 截图、资源目录与设计说明
├─ runtime/                  # 运行时配置与本地密钥，默认不提交敏感内容
├─ docker-compose.yml        # 本地一键启动
├─ README.md                 # 中文说明
└─ README.en.md              # English README
```

## 快速启动

首次需要管理员权限时，设置环境变量 `APP_BOOTSTRAP_ADMIN_PASSWORD` 为自行生成的私人密码（至少 12 个字符、最多 72 字节，同时包含英文字母和数字），再启动后端。Docker Compose 在 `.env` 中设置；手动启动在当前终端或运行配置中设置（Spring Boot 不会自动读取根目录 `.env`）。管理员用户名为 `admin`，用自己设置的密码登录。未配置时，历史默认管理员保持锁定，普通用户仍可注册使用。

升级时会自动锁定仍使用历史公开密码的管理员并使旧登录令牌失效；已改过密码的账号不会被重置，主动禁用的账号不会自动恢复。成功初始化后可移除此变量，日常改密使用个人中心。

### 方式一：Docker Compose

1. 准备环境变量：

```powershell
Copy-Item .env.example .env
```

2. 启动全部服务：

```powershell
docker compose up -d --build
```

3. 访问服务：

- 前端：http://localhost:5173
- 后端：http://localhost:8083
- MySQL：localhost:3307
- Redis：localhost:6379
- Qdrant：http://localhost:6333

4. 查看日志 / 停止服务：

```powershell
docker compose logs -f backend frontend
docker compose down
```

### 方式二：本地手动启动

后端（需 JDK 17+）：

```powershell
Set-Location backend
mvn spring-boot:run
```

前端（需 Node.js 20+）：

```powershell
Set-Location frontend
npm install
npm run dev
```

如需向量检索能力，启动 Qdrant：

```powershell
docker run -d --name qdrant -p 6333:6333 -p 6334:6334 -v qdrant_storage:/qdrant/storage qdrant/qdrant
```

## 核心配置

数据库表结构由 Flyway（`backend/src/main/resources/db/migration`，V1–V44）自动管理，后端启动时自动建表并演进结构。

后端遵循**“本地默认能跑、生产显式严格”**的设计：
- **本地开发（默认）**：开箱即用。MySQL 密码默认 `123456789`（与 Docker Compose 一致），JWT 密钥内存随机生成，数据库密钥加密口令自动落盘到 `runtime/secret-encryption.key` 复用。
- **生产环境**（激活 `prod` profile 或 `app.security.require-explicit-secrets=true`）：`SPRING_DATASOURCE_PASSWORD`、`APP_JWT_SECRET`、`APP_SECRET_ENCRYPTION_KEY` 必须显式提供且满足长度要求，缺失时拒绝启动（参考 `.env.example`）。

| 变量 | 说明 |
| --- | --- |
| `SPRING_DATASOURCE_URL` | MySQL 连接地址 |
| `SPRING_DATASOURCE_USERNAME` | MySQL 用户名 |
| `SPRING_DATASOURCE_PASSWORD` | MySQL 密码（生产必填；本地默认 `123456789`） |
| `SPRING_REDIS_HOST` | Redis 地址 |
| `SPRING_REDIS_SSL_ENABLED` | Redis / Valkey 是否启用 TLS |
| `APP_AI_ENABLED` | 是否启用 AI 能力 |
| `APP_AI_MOCK_MODE` | 是否启用 Mock 演示模式 |
| `APP_AI_CHAT_PROVIDER_TYPE` | 聊天模型 Provider |
| `APP_AI_BASE_URL` / `APP_AI_CHAT_PATH` | Chat API 地址与路径 |
| `APP_AI_API_KEY` / `APP_AI_DEFAULT_MODEL` | Chat API Key 与默认模型 |
| `APP_AI_EMBEDDING_BASE_URL` / `APP_AI_EMBEDDING_API_KEY` | Embedding API 地址与密钥 |
| `APP_AI_DEFAULT_EMBEDDING_MODEL` | 默认 Embedding 模型 |
| `APP_QDRANT_BASE_URL` / `APP_QDRANT_API_KEY` | Qdrant 地址与密钥 |
| `APP_QDRANT_COLLECTION_NAME` | Qdrant Collection 名称 |
| `APP_JWT_SECRET` | JWT 密钥（生产必填，至少 32 字符） |
| `APP_BOOTSTRAP_ADMIN_PASSWORD` | 初始管理员私人密码（至少 12 字符，含字母和数字） |
| `APP_SECRET_ENCRYPTION_KEY` | 数据库中 AI API Key 加密口令（生产必填，至少 16 字符） |
| `APP_FILE_UPLOAD_DIR` | 上传文件与托管教材保存目录，默认 `./uploads` |
| `VITE_API_BASE_URL` | 前端生产环境后端 API 地址 |

## 常用接口

| 模块 | 接口示例 |
| --- | --- |
| 认证与账号 | `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/login/email`, `GET /api/user/profile` |
| 学习资料库 | `GET /api/resources/page`, `POST /api/resources/{id}/import`, `POST /api/resources/admin/upload`, `GET /api/resources/files/{slug}/{filename}` |
| 个人资料 | `POST /api/material/upload`, `GET /api/material/page`, `POST /api/material/{id}/parse` |
| 个人笔记 | `GET /api/notes/page`, `POST /api/notes`, `POST /api/notes/images` |
| AI 任务 | `POST /api/ai/tasks/material/{materialId}/summary`, `POST /api/ai/tasks/material/{materialId}/question-set` |
| 练习与错题 | `POST /api/practice/start`, `POST /api/practice/submit`, `GET /api/wrong-questions/page`, `GET /api/knowledge-mastery/overview` |
| RAG 与评测 | `GET /api/rag/retrieve-preview`, `POST /api/rag/eval/datasets/{datasetId}/runs?async=true`, `POST /api/rag/eval/runs/{runId}/generation-eval` |
| Agent 助手 | `POST /api/assistant/sessions`, `POST /api/assistant/sessions/{sessionId}/messages/stream` |
| 系统管理（Admin） | `GET /api/ai/admin/profiles`, `GET /api/ai/admin/usage/overview`, `GET /api/admin/users/page`, `GET /api/admin/security-audit/page`, `GET /api/admin/system/health` |
| 文档与探针 | `GET /swagger-ui.html`, `GET /v3/api-docs`, `GET /actuator/health`, `GET /actuator/info`（生产环境默认关闭公开 Swagger 与健康细节） |

## 部署与测试

```powershell
# 前端检查与构建
Set-Location frontend
npm run lint && npm run test && npm run build

# 后端测试与打包
Set-Location backend
mvn -B test
mvn -DskipTests package
```

推送至 `master` 分支后，GitHub Actions 自动运行前后端 CI 检查并部署至阿里云 ECS（`systemd` 托管后端 JAR，`nginx` 托管前端静态资源与 `/api` 反向代理）。

## License

本项目用于学习、毕业设计、课程设计与作品集展示。若用于商业用途，请先确认依赖组件与模型服务的许可要求。
