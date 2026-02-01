# DocuMind - Intelligent Document Assistant

DocuMind is your AI-powered research assistant that helps you instantly understand, analyze, and chat with your documents.

---

#  Installation Guide

Choose the installation method that best fits your environment:

| Method | Docker Required | Source Code | Best For |
|--------|----------------|-------------|----------|
| [Option 1: Docker Image Only](#option-1-docker-image-only-easiest) | ✅ Yes | ❌ No | End users, Production deployment |
| [Option 2: Codebase + Docker](#option-2-codebase-with-docker-recommended-for-developers) | ✅ Yes | ✅ Yes | Developers (recommended) |
| [Option 3: Codebase + Local PostgreSQL](#option-3-codebase-without-docker-local-postgresql) | ❌ No | ✅ Yes | Advanced users, No Docker environments |

## Common Prerequisites (All Options)

Before proceeding with any installation method, ensure you have:

1.  **Ollama** installed and running on your machine
    - Download from: [https://ollama.ai](https://ollama.ai)
2.  **Required AI Models** pulled:
    ```bash
    ollama pull qwen2.5:3b-instruct   # Text generation model
    ollama pull llava:7b               # Vision model for images
    ```

### About the Embedding Model

| Model | Purpose | Provider | Action Required |
|-------|---------|----------|-----------------|
| `qwen2.5:3b-instruct` | Text generation (chat responses) | Ollama | `ollama pull` required |
| `llava:7b` | Vision/image analysis | Ollama | `ollama pull` required |
| `AllMiniLmL6V2` | Text embeddings (semantic search) | **Local** (bundled) | ✅ No action needed |

The embedding model (`AllMiniLmL6V2`) is **bundled with the application** via LangChain4j's ONNX runtime. It runs locally on CPU without requiring Ollama or any external service.

### Audio/Video Transcription (Optional)

DocuMind can transcribe audio and video files locally using OpenAI's Whisper model. This feature requires:

| Component | Purpose | Installation |
|-----------|---------|--------------|
| **FFmpeg** | Audio/video decoding | Required for Whisper |
| **OpenAI Whisper** | Speech-to-text transcription | Python package |

#### Installing FFmpeg

**Windows (choose one):**
```powershell
# Option 1: Using winget (recommended)
winget install ffmpeg

# Option 2: Using Chocolatey
choco install ffmpeg

# Option 3: Manual download from https://ffmpeg.org/download.html
```

**Linux:**
```bash
sudo apt install ffmpeg    # Ubuntu/Debian
sudo dnf install ffmpeg    # Fedora
```

**macOS:**
```bash
brew install ffmpeg
```

#### Installing Whisper

```bash
pip install openai-whisper
```

#### Whisper Model Sizes

Configure the model size in `application.yml` based on your needs:

| Model | Size | Speed | Accuracy | VRAM Required |
|-------|------|-------|----------|---------------|
| `tiny` | 39M | Fastest | Lower | ~1 GB |
| `base` | 74M | Fast | Good | ~1 GB |
| `small` | 244M | Medium | Better | ~2 GB |
| `medium` | 769M | Slow | High | ~5 GB |
| `large` | 1550M | Slowest | Best | ~10 GB |

**Configuration (`application.yml`):**
```yaml
transcription:
  whisper:
    model-size: base           # Options: tiny, base, small, medium, large
  ffmpeg-path: ""              # Auto-detected; set custom path if needed
  timeout-minutes: 30          # Timeout for long recordings
```

**Environment variables:**
```bash
WHISPER_MODEL_SIZE=base        # Whisper model size
FFMPEG_PATH=/path/to/ffmpeg    # Custom FFmpeg path (optional)
```

#### Supported Formats

| Audio | Video |
|-------|-------|
| MP3, WAV, M4A, OGG, FLAC, AAC, WMA | MP4, MOV, AVI, MKV, WEBM, M4V |

### Using Custom Models

If you have different Ollama models installed, update the model names in `docker-compose.yml` (or `docker-compose.prod.yml` for production):

```yaml
environment:
  - OLLAMA_MODEL_NAME=your-custom-model:tag         # Default: qwen2.5:3b-instruct
  - OLLAMA_VISION_MODEL_NAME=your-vision-model:tag  # Default: llama3.2-vision:latest
```

**Popular alternatives:**
| Type | Model Options |
|------|---------------|
| Text Generation | `llama3.2:3b`, `mistral:7b`, `qwen2.5:7b-instruct` |
| Vision | `llava:7b`, `llava:13b`, `llama3.2-vision:latest` |

---

## Option 1: Docker Image Only (Easiest)

**Best for:** End users who want to run the application without source code.

### Prerequisites
- Docker & Docker Compose installed
- Ollama running on host machine (see Common Prerequisites)

### Installation Steps

**If you received the pre-built image (`ragbot-app.tar`):**

```bash
# 1. Load the Docker image
docker load < ragbot-app.tar

# 2. Start the application
docker-compose up -d

# 3. Access the application
# Open http://localhost:8080 in your browser
```

**If building from source:**

```bash
# 1. Build the Docker image
docker build -t ragbot-app .

# 2. Start all services (app + database)
docker-compose -f docker-compose.yml up --build -d

# 3. Access the application
# Open http://localhost:8080 in your browser
```

### What This Does
- Starts the application container on port **8080**
- Starts PostgreSQL with pgvector on port **5436**
- Automatically initializes the database with required extensions
- Connects to your local Ollama instance via `host.docker.internal`

### Automated Setup Scripts (Windows)

DocuMind provides automated scripts to handle environment setup, database initialization, and application startup:

**Option A: Setup with Docker (Recommended for Users)**
```powershell
powershell -ExecutionPolicy Bypass -File .\setup-with-docker.ps1
```
*   Ensures Docker is running
*   Builds the application and starts all services (app + db)
*   Automatically initializes the PostgreSQL vector database

**Option B: Setup without Docker (Native Local)**
```powershell
powershell -ExecutionPolicy Bypass -File .\setup-without-docker.ps1
```
*   Checks for local Java and PostgreSQL installations
*   **Automatic Database Setup:** Automatically creates the `ragbot` database and required extensions (`pgvector`, `uuid-ossp`) if PostgreSQL is running locally
*   Sets up required environment variables and starts the backend

---

## Option 2: Codebase with Docker (Recommended for Developers)

**Best for:** Developers who want fast iteration with hot-reload while using Docker for the database.

### Prerequisites
- Docker Desktop installed (for PostgreSQL database)
- Java 17+ and Maven installed
- Node.js 18+ installed (for frontend development)
- Ollama running on host machine (see Common Prerequisites)

### Installation Steps

#### Step 1: Start the Database (Docker)

Start only the PostgreSQL service:
```bash
docker-compose up -d postgres
```
*This starts PostgreSQL with `pgvector` pre-installed on port **5436**.*

#### Step 2: Start the Backend

**Option A: Using the Setup Script (Windows)**
```powershell
powershell -ExecutionPolicy Bypass -File .\setup-without-docker.ps1
```
- When prompted for **Database Port**, enter `5436`
- Use default values for other prompts (`localhost`, `ragbot`, `postgres`, `postgres`)

**Option B: Manual Start**
```powershell
# Set environment variables and run
$env:DB_HOST="localhost"; $env:DB_PORT="5436"; mvn spring-boot:run
```

Or on Linux/Mac:
```bash
DB_HOST=localhost DB_PORT=5436 mvn spring-boot:run
```

#### Step 3: Start the Frontend (Optional - for development)

If you want to run the frontend separately with hot-reload:
```bash
cd frontend
npm install
npm start
```

*Note: The backend already serves the built frontend at http://localhost:8080. Running the frontend separately is only needed for frontend development.*

### Access Points
- **Full Application:** http://localhost:8080
- **Frontend Dev Server:** http://localhost:3000 (if running separately)

---

## Option 3: Codebase without Docker (Local PostgreSQL)

**Best for:** Users who cannot or prefer not to use Docker, or already have PostgreSQL installed.

### Prerequisites
- **PostgreSQL 15+** installed locally with the **pgvector extension**
- Java 17+ and Maven installed
- Node.js 18+ installed (for frontend development)
- Ollama running on host machine (see Common Prerequisites)

### Installing pgvector Extension

The pgvector extension is required for vector embeddings. Installation varies by platform:

**Windows (Manual Installation):**

1. **Check your PostgreSQL version:**
   ```sql
   SELECT version();
   ```

2. **Download the matching pgvector build:**
   - Go to: https://github.com/andreiramani/pgvector_pgsql_windows/releases
   - Download the version matching your PostgreSQL (e.g., `pgvector-0.8.0-pg15` for PostgreSQL 15)

3. **Copy files to your PostgreSQL installation:**
   
   Locate your PostgreSQL installation directory (examples):
   - Standard installation: `C:\Program Files\PostgreSQL\15\`
   - OpenText iHub: `C:\OpenText\InformationHub254\modules\BIRTiHub\iHub\postgresql\`

   Copy the downloaded files:
   | File | Destination |
   |------|-------------|
   | `vector.control` | `<POSTGRES_DIR>\share\extension\` |
   | `vector--*.sql` (all SQL files) | `<POSTGRES_DIR>\share\extension\` |
   | `vector.dll` | `<POSTGRES_DIR>\lib\` |

4. **Restart PostgreSQL service** (if running)

5. **Enable the extension:**
   ```sql
   CREATE EXTENSION IF NOT EXISTS vector;
   ```

**macOS (Homebrew):**
```bash
brew install pgvector
```

**Linux (Ubuntu/Debian):**
```bash
sudo apt install postgresql-15-pgvector
```

### Installation Steps

#### Step 1: Create Database and Enable Extensions

Connect to PostgreSQL and run:
```sql
-- Create the database
CREATE DATABASE ragbot;

-- Connect to the database
\c ragbot

-- Enable required extensions
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pg_trgm;
```

Or run the provided initialization script:
```bash
psql -U postgres -d ragbot -f init-db.sql
```

#### Step 2: Start the Backend

**Option A: Using the Setup Script (Windows)**
```powershell
powershell -ExecutionPolicy Bypass -File .\setup-without-docker.ps1
```
- Enter your local PostgreSQL configuration when prompted
- Default port is `5432` for local PostgreSQL installations

**Option B: Manual Start**
```powershell
# Set environment variables for your local PostgreSQL
$env:DB_HOST="localhost"
$env:DB_PORT="5432"
$env:DB_NAME="ragbot"
$env:DB_USER="postgres"
$env:DB_PASSWORD="your_password"

# Run the application
mvn spring-boot:run
```

Or on Linux/Mac:
```bash
DB_HOST=localhost DB_PORT=5432 DB_NAME=ragbot DB_USER=postgres DB_PASSWORD=your_password mvn spring-boot:run
```

#### Step 3: Start the Frontend (Optional - for development)

```bash
cd frontend
npm install
npm start
```

### Access Points
- **Full Application:** http://localhost:8080
- **Frontend Dev Server:** http://localhost:3000 (if running separately)

---

##  Key Features

| Feature | Description |
|---------|-------------|
| **Chat with Documents** | Upload PDFs, Word docs, Excel sheets, or Images and ask questions in plain English |
| **Instant Summaries** | Get automatic executive summaries and key points on upload |
| **Smart Knowledge Base** | Build a library of documents and URLs for complex Q&A |
| **Log Analysis** | Specialized parsing for iHub logs with root cause detection |
| **GitLab Integration** | Peer-review Merge Requests with AI-powered code analysis |
| **ValueEdge Integration** | Link defects and requirements for context-aware reviews |
| **Confluence Integration** | Index and chat with Confluence pages via URL |
| **Image Analysis** | OCR + Vision AI for text extraction from images |
| **Voice Input** | Ask questions hands-free using speech-to-text |
| **Role-Based Personalization** | Adapts responses based on your role (Architect, DevOps, etc.) |
| **Multi-Model Support** | Switch between any Ollama model in real-time |

##  Personalization & Roles

DocuMind adapts its answers based on who you are. You can select a predefined role or create a custom persona.

### Predefined Roles
*   **Solutions Architect:** Focuses on code review, security, performance, and high-level architectural decisions.
*   **DevOps Engineer:** Sets the baseline technical depth and context for answers.
*   **Frontend Developer:** Focuses on UI/UX, JavaScript frameworks, and client-side development.
*   **Backend Engineer:** Focuses on server-side architecture, APIs, and system design.
*   **QA Engineer:** Focuses on testing strategies, automation, and quality assurance.
*   **Engineering Manager:** Focuses on high-level summaries and management perspectives.

### Custom Persona
Want something specific? You can define a **Custom Persona** (e.g., *"Explain it to me like I'm 5"* or *"Always provide CLI commands"*).
*   *Note: If a Custom Persona is defined, it takes precedence over the selected role.*

##  Supported File Types

| Category | Formats |
|----------|---------|
| **Documents** | PDF, DOCX, DOC, TXT, MD |
| **Spreadsheets** | XLSX, XLS, CSV |
| **Presentations** | PPTX, PPT |
| **Images** | PNG, JPG, JPEG, GIF, BMP, TIFF |
| **Code** | Java, Python, JS, TS, C, C++, Go, Rust, Ruby, PHP |
| **Data** | JSON, XML, YAML, YML, HTML |
| **Logs** | LOG files with pattern analysis |
| **SQL** | SQL scripts with schema analysis |

##  GitLab Integration

DocuMind integrates with GitLab to provide intelligent code reviews.

*   **Commit Reviews:** Paste a GitLab commit URL (e.g., `.../-/commit/...`) to get a comprehensive review of the changes.
*   **Merge Request Reviews:** Paste a Merge Request URL to analyze the entire MR.
*   **Senior Developer Persona:** The AI automatically adopts a "Senior Developer" persona for these reviews.
*   **Requirement Alignment (ValueEdge):** Automatically extracts linked ValueEdge IDs from the MR description or code and validates if the changes align with the stated requirements/acceptance criteria.
*   **Post Comments to GitLab:** After reviewing, post AI-generated feedback directly to the Merge Request.
*   **Rephrase for Comments:** AI can rephrase lengthy reviews into concise comments suitable for GitLab.

##  ValueEdge Integration

DocuMind integrates with OpenText ValueEdge (ALM Octane) for requirement-aware workflows:

*   **Fetch Context:** Pulls ticket descriptions, acceptance criteria, and comments automatically
*   **Auto-Link:** Mention a ticket ID (e.g., `Issue 12345`) and DocuMind fetches the relevant context
*   **Post Feedback:** Post AI-generated summaries back to ValueEdge as comments
*   **Log Correlation:** Searches ValueEdge for related defects when analyzing error logs

##  Confluence Integration

DocuMind allows you to index and chat with Confluence pages directly.

*   **Page Indexing:** Paste a Confluence page URL to index its content.
*   **Authentication:** Requires a Personal Access Token (PAT) configured in your user settings.
*   **Privacy:** Respects Confluence permissions via your specific PAT.


##  Configuration

Key settings in `application.yml`:

```yaml
ollama:
  base-url: http://localhost:11434
  model-name: qwen2.5:3b-instruct      # Text generation model
  vision-model-name: llava:7b          # Vision model for images
  timeout: 180                         # Request timeout (seconds)
```

---

##  Shipping to Customer (No Source Code)

To distribute the application without sharing source code:

### 1. Build the Artifacts

```bash
# Build the Docker image
docker build -t ragbot-app .

# Save the image to a file
docker save ragbot-app > ragbot-app.tar
```

### 2. Files to Send
| File | Purpose |
|------|---------|
| `ragbot-app.tar` | The application Docker image |
| `docker-compose.prod.yml` | **Required** - Rename to `docker-compose.yml` for customer |
| `init-db.sql` | Database initialization script |

>  **Important:** If the customer uses different Ollama models, they must update the model names in `docker-compose.yml` before running:
> ```yaml
> - OLLAMA_MODEL_NAME=their-model-name
> - OLLAMA_VISION_MODEL_NAME=their-vision-model-name
> ```

### 3. Customer Installation Instructions

Provide these instructions to your customer:

```bash
# 1. Install Ollama and pull required models
ollama pull qwen2.5:3b-instruct
ollama pull llava:7b

# 2. Load the Docker image
docker load < ragbot-app.tar

# 3. Rename docker-compose.prod.yml to docker-compose.yml (if not already done)
mv docker-compose.prod.yml docker-compose.yml   # Linux/Mac
# or: ren docker-compose.prod.yml docker-compose.yml   # Windows

# 4. (Optional) Edit docker-compose.yml to change model names if using different models

# 5. Start the system
docker-compose -f docker-compose.yml up -d

# 6. Access the application at http://localhost:8080
```

---

## 🔧 Troubleshooting

### Common Issues

| Issue | Solution |
|-------|----------|
| `Connection refused` to database | Ensure PostgreSQL is running and the port is correct (5436 for Docker, 5432 for local) |
| `pgvector extension not found` | Install pgvector or use the Docker database option |
| Ollama connection error | Ensure Ollama is running: `ollama serve` |
| Port 8080 already in use | Stop the conflicting service or change the port in `application.yml` |

### Verifying Services

```bash
# Check if PostgreSQL is running (Docker)
docker ps | grep postgres

# Check if Ollama is running
curl http://localhost:11434/api/tags

# Check application health
curl http://localhost:8080/actuator/health
```

##  API Documentation

Full API documentation is available via Swagger UI:

| Resource | URL |
|----------|-----|
| **Swagger UI** | [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) |
| **OpenAPI JSON** | [http://localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs) |

**Key Endpoints:**
- `POST /api/ask` - Ask questions about your documents
- `GET /api/documents` - List uploaded documents
- `POST /analyze/document` - Analyze logs/docs without storing
- `GET /api/conversations` - Get chat history

##  How to Use

1.  **Upload:** Drag and drop a file or paste a URL in the sidebar.
2.  **Select Persona:** (Optional) Go to profile settings to set your role.
3.  **Select Model:** (Optional) Choose a different Ollama model from the dropdown.
4.  **Ask:** Chat with your documents! The AI answers based on content and persona.
5.  **Follow-up:** Ask follow-up questions naturally - context is preserved.
6.  **New Chat:** Start a new conversation when you hit the 100-message limit or want a fresh start.

##  Credential Management

Store API tokens securely for integrated services:

**Supported:** Confluence, ValueEdge, GitLab

Configure credentials in **Profile Settings** → **Credentials** tab.

---
*Powered by Spring Boot, LangChain4j, React, Ollama, and PostgreSQL.*
