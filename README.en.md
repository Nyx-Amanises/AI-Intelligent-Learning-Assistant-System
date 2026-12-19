# XingYue (星阅) · AI Intelligent Learning Assistant System

**Language**: [中文](README.md) | English

> A full-stack AI learning assistant designed for self-directed study and course review: **Open Course Resource Library & PDF Reader -> Personal Material Parsing & Multimodal OCR -> BM25+RRF Hybrid RAG -> AI Summary & Quiz Generation -> Online Practice & Mistake Review -> Yuque-style Notes -> Agent Tool Orchestration -> Retrieval & Generation Evaluation**.

![XingYue AI Intelligent Learning Assistant System Social Preview](docs/images/social-preview.png)

## Highlights

- **Open Course Library & Immersive PDF Reader**: 500+ curated university & CS open textbooks (portrait book-cover grid, multi-subject filtering, view/bookmark stats) with continuous-scroll virtualized PDF reading, outline navigation, reflow mode, selection-to-AI Q&A, and one-click note capture. Hosted static files strictly enforce publication status (`PUBLISHED` / `DRAFT` / `WITHDRAWN`).
- **Engineering-Grade RAG & Dual Evaluation**: Powered by Qdrant + Okapi BM25 with 4 retrieval strategies (`TEXT`, `VECTOR_ONLY`, `VECTOR_RERANK`, `HYBRID_RRF`) and **cross-material joint retrieval**. Asynchronous evaluation runner prevents long-transaction locks and tracks **Hit@K, Recall@K, MRR, unanswerable abstention trigger rate, and RAGAs-style generation audit (faithfulness, relevance, citation support, abstention rate)** with grouped comparison charts and Markdown/CSV export.
- **Multimodal OCR & Learning Loop**: Supports PDF / DOCX / TXT / MD parsing and configurable sliding-window chunking, with automatic vision-LLM OCR fallback (up to 8 pages) for scanned PDFs and photos. Connects AI summaries, question sets, online practice, AI short-answer grading, mistake collection, and knowledge mastery analytics.
- **Agent Study Assistant & 3-Pane Notes**: SSE streaming responses, bounded multi-turn context, structured clarification cards, generative UI cards (`ui:quiz`, `ui:steps`, `ui:cards`), and 20 permission-scoped tools; plus a full-screen 3-pane Tiptap rich-text notebook with optimistic conflict detection and inline AI writing assistance.
- **Zero-Config User Experience & Admin Governance**: Regular learners use AI features out-of-the-box (password, passwordless email code, and OAuth login). Administrators centrally manage multi-profile model/API keys, live token & cost analytics, user status/force-logout governance, and 13 types of security audit logs.

## Live Demo & Repository

- Live Demo: [https://8.137.192.55](https://8.137.192.55)
- GitHub Repository: [https://github.com/Nyx-Amanises/AI-Intelligent-Learning-Assistant-System](https://github.com/Nyx-Amanises/AI-Intelligent-Learning-Assistant-System)

> Register a regular account (`USER` role) to explore the full learning workflow. Model credentials and system governance are centrally managed by administrators so learners enjoy zero-config AI capabilities.

Production is automatically deployed to **Aliyun ECS (Nginx + systemd)** via **GitHub Actions** (see [`.github/workflows/deploy-ecs.yml`](.github/workflows/deploy-ecs.yml)).

## Contact

For questions or suggestions, email: `3111471949@qq.com`
> Note: Please include "AI Learning System + your purpose" in the subject line.

## Screenshots

| Welcome & Auth Portal | Course Resource Library |
| --- | --- |
| ![Welcome](docs/images/login.png) | ![Resource Library](docs/images/home.png) |

| Immersive PDF Reader | Agent Study Assistant |
| --- | --- |
| ![PDF Reader](docs/images/reader.png) | ![Agent Study Assistant](docs/images/agent.png) |

| Personal Materials | RAG Retrieval & Generation Evaluation |
| --- | --- |
| ![Materials](docs/images/materials.png) | ![RAG Evaluation](docs/images/rag-eval.png) |

| Learning Analytics | Admin AI Usage Console |
| --- | --- |
| ![Learning Analytics](docs/images/analytics.png) | ![AI Usage](docs/images/ai-config.png) |

| Admin User Governance & Security Audit | |
| --- | --- |
| ![User & Security Console](docs/images/admin-security.png) | |

## Core Capabilities

### 1. Resource Library & Material-Driven Learning Loop

- Browse open textbooks and official course references across 20+ disciplines (see [Learning Resource Catalog](docs/learning-resource-catalog.md)); admins can upload PDF/TXT/MD books with automatic cover extraction and strict status-based file access control.
- Upload PDF / DOCX / TXT / MD or import web pages; scanned PDFs and images automatically fall back to vision-LLM OCR when a live model is configured.
- Configurable chunking (200–4000 chars, 0–500 overlap) with PDF page/section provenance and automatic stale-index detection.
- Asynchronous AI summaries, quiz generation, online practice (5,000-char written answers + AI grading), mistake review, mastery statistics, and 3-pane Tiptap personal notebooks.

### 2. Hybrid RAG & Dual Evaluation Suite

- **4 Retrieval Strategies**: `TEXT`, `VECTOR_ONLY`, `VECTOR_RERANK`, and `HYBRID_RRF` (Qdrant dense vectors + Okapi BM25 fused via Reciprocal Rank Fusion `k=60`), plus **cross-material joint retrieval** (`/api/rag/retrieve-preview`) with per-hit source attribution and automatic fallback notices.
- **Async Non-Blocking Evaluation**: Short-transaction snapshot creation -> background bounded-pool sample execution -> short-transaction aggregation, with live frontend polling and startup recovery for interrupted runs.
- **Unanswerable & Generation Audit**: Supports `answerable=false` negative samples (excluded from Hit@K/MRR and scored separately on insufficient-evidence trigger rate) and one-click RAGAs-style generation quality auditing (`POST /api/rag/eval/runs/{runId}/generation-eval`).
- **Experiment Comparison & Export**: Side-by-side comparison of 2–3 runs with SHA-256 corpus/sample comparability guards, grouped metric bar charts, and one-click Markdown/CSV report export, plus CMRC2018 batch import.

### 3. Agent Study Assistant

- SSE streaming chat with numbered RAG citations `[1][2]`, bounded multi-turn history (up to 10 turns / 24,000 chars), and user learning preference memory.
- Structured clarification cards, generative UI blocks (`ui:quiz`, `ui:steps`, `ui:cards`), task confirmation workflow for long-running generations, and strict guardrails blocking destructive actions.

### 4. Admin Console & Security Governance

- **Centralized AI Profiles & Usage Analytics**: Multi-profile Chat/Embedding key management (encrypted at rest, masked in UI), live connectivity tests, token/cost charts, paginated call logs, and Mock mode with immutable provenance badges.
- **User Governance & Security Audit Logs**: Search/filter registered users, enable/disable accounts (self-protection & last-admin protection, instant JWT revocation via `tokenVersion`), force logout, and searchable audit trail across 13 security event types.
- **Async Task Center**: Bounded executor queue for summaries, quizzes, short-answer grading, and embeddings with retry, redispatch, and startup recovery.

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Frontend | Vue 3, TypeScript, Vite, Pinia, Vue Router, Element Plus, Axios, Tiptap, PDF.js |
| Backend | Spring Boot 3.3, Java 17, MyBatis Plus, Flyway, JWT, Bean Validation, PDFBox, Apache POI |
| Data & Cache | MySQL 8, Redis |
| RAG & Eval | Qdrant, Embedding API, Okapi BM25 + RRF, Hit@K / Recall@K / MRR & RAGAs-style Audit |
| AI | OpenAI-compatible Chat / Vision OCR API, SSE Streaming, Function Calling, Mock Mode |
| DevOps | Docker Compose, Nginx, systemd, GitHub Actions (CI + Aliyun ECS CD) |

## Quick Start

For initial administrator access, set `APP_BOOTSTRAP_ADMIN_PASSWORD` to a private password (12–72 UTF-8 bytes, containing letters and digits) before starting the backend (in `.env` for Docker Compose, or in your shell/IDE environment for manual startup). Log in as `admin`; leaving it unset keeps the historical default admin locked while regular users can still register.

### Option 1: Docker Compose

```powershell
Copy-Item .env.example .env
docker compose up -d --build
```

Services: Frontend `http://localhost:5173`, Backend `http://localhost:8083`, MySQL `localhost:3307`, Redis `localhost:6379`, Qdrant `http://localhost:6333`.

### Option 2: Manual Startup

```powershell
# Backend (JDK 17+)
Set-Location backend
mvn spring-boot:run

# Frontend (Node.js 20+)
Set-Location frontend
npm install
npm run dev
```

Database schema is managed automatically by Flyway (`V1`–`V44`). Production environments (`prod` profile or `app.security.require-explicit-secrets=true`) require explicit `SPRING_DATASOURCE_PASSWORD`, `APP_JWT_SECRET` (>= 32 chars), and `APP_SECRET_ENCRYPTION_KEY` (>= 16 chars); see `.env.example`.

## Common APIs

| Module | Example APIs |
| --- | --- |
| Auth & Profile | `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/login/email`, `GET /api/user/profile` |
| Resource Library | `GET /api/resources/page`, `POST /api/resources/{id}/import`, `POST /api/resources/admin/upload`, `GET /api/resources/files/{slug}/{filename}` |
| Materials & Notes | `POST /api/material/upload`, `POST /api/material/{id}/parse`, `GET /api/notes/page` |
| AI Tasks | `POST /api/ai/tasks/material/{materialId}/summary`, `POST /api/ai/tasks/material/{materialId}/question-set` |
| Practice & Analytics | `POST /api/practice/start`, `POST /api/practice/submit`, `GET /api/wrong-questions/page`, `GET /api/learning-analytics/overview` |
| RAG & Evaluation | `GET /api/rag/retrieve-preview`, `POST /api/rag/eval/datasets/{datasetId}/runs?async=true`, `POST /api/rag/eval/runs/{runId}/generation-eval` |
| Agent Assistant | `POST /api/assistant/sessions`, `POST /api/assistant/sessions/{sessionId}/messages/stream` |
| Admin Governance | `GET /api/ai/admin/profiles`, `GET /api/ai/admin/usage/overview`, `GET /api/admin/users/page`, `GET /api/admin/security-audit/page`, `GET /api/admin/system/health` |
| OpenAPI & Actuator | `GET /swagger-ui.html`, `GET /v3/api-docs`, `GET /actuator/health`, `GET /actuator/info` (public Swagger UI & detailed health disabled by default in `prod`) |

## License

For educational, graduation project, and portfolio use. Verify third-party dependency and LLM provider licenses before commercial deployment.
