package com.example.projects

import com.example.files.ProjectSourceFile
import com.example.files.ProvisionFileSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class AuditSeverity(val labelPt: String) {
    CRITICAL("Crítico"),
    WARNING("Atenção"),
    INFO("Sugestão")
}

data class ProjectAuditFinding(
    val severity: AuditSeverity,
    val filePath: String,
    val lineHint: Int?,
    val title: String,
    val recommendation: String
)

enum class ProvisionTemplateKind(
    val id: String,
    val titlePt: String,
    val subtitlePt: String
) {
    DOCKER_STACK(
        id = "docker",
        titlePt = "Docker & Compose",
        subtitlePt = "Dockerfile multi-stage, .dockerignore e docker-compose.yml"
    ),
    GITHUB_ACTIONS_CI(
        id = "ci",
        titlePt = "CI/CD GitHub Actions",
        subtitlePt = "Pipeline de build e testes automatizados"
    ),
    SECURITY_HYGIENE(
        id = "hygiene",
        titlePt = "Higiene & Ambiente",
        subtitlePt = ".gitignore seguro e .env.example documentado"
    ),
    TECH_README(
        id = "readme",
        titlePt = "README Técnico",
        subtitlePt = "Documentação de arquitetura, setup e comandos"
    ),
    STARTER_NODE_TS_API(
        id = "node_ts_api",
        titlePt = "API Node/TS Base",
        subtitlePt = "Servidor HTTP TypeScript pronto com Dockerfile e testes"
    ),
    STARTER_PYTHON_FASTAPI(
        id = "python_fastapi",
        titlePt = "API Python FastAPI",
        subtitlePt = "Serviço FastAPI modularizado com requirements e Dockerfile"
    ),
    STARTER_KOTLIN_MODULE(
        id = "kotlin_module",
        titlePt = "Módulo Kotlin Compose",
        subtitlePt = "Scaffold limpo MVVM com ViewModel e StateFlow"
    )
}

object ProjectWorkspaceEngine {

    private val secretPatterns: List<Pair<String, Regex>> = listOf(
        "Possível chave AWS ou secreta exposta" to Regex("""AKIA[0-9A-Z]{16}"""),
        "Possível chave privada ou token Bearer hardcoded" to Regex("""-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"""),
        "Possível chave de API hardcoded no código" to Regex(
            """(?i)(?:api[_-]?key|secret[_-]?key|auth[_-]?token|password|passwd|client[_-]?secret)\s*[:=]\s*["'][^"'\s]{10,}["']"""
        ),
        "Chave Google/Firebase literal detectada" to Regex("""AIza[0-9A-Za-z\-_]{30,}"""),
        "Token GitHub ou OpenAI literal detectado" to Regex("""(?:ghp_[0-9A-Za-z]{25,}|sk-[0-9A-Za-z\-_]{20,})""")
    )

    private val cleartextHttpRegex = Regex("""http://(?!localhost|127\.0\.0\.1|10\.0\.2\.2|schemas\.android\.com|www\.w3\.org)[a-zA-Z0-9.-]+""")
    private val sqlConcatRegex = Regex("""(?i)(?:SELECT|INSERT|UPDATE|DELETE)\s+.{0,80}(?:\$\{|\+\s*[a-zA-Z_]|%s)""")
    private val todoFixmeRegex = Regex("""(?i)\b(?:TODO|FIXME|HACK|XXX)\b""")

    fun detectStack(
        paths: List<String>,
        sampleTextMap: Map<String, String> = emptyMap()
    ): String {
        val lowerPaths = paths.map { it.lowercase(Locale.ROOT) }
        val fileNames = lowerPaths.map { it.substringAfterLast('/') }.toSet()
        val combinedText = sampleTextMap.values.joinToString("\n").lowercase(Locale.ROOT)

        val tags = mutableListOf<String>()

        if ("build.gradle.kts" in fileNames || "build.gradle" in fileNames || lowerPaths.any { it.endsWith(".kt") }) {
            if ("android" in combinedText || "compose" in combinedText || "androidmanifest.xml" in fileNames) {
                tags += "Android / Kotlin"
            } else {
                tags += "Kotlin / Gradle"
            }
        }
        if ("pubspec.yaml" in fileNames || lowerPaths.any { it.endsWith(".dart") }) {
            tags += "Flutter / Dart"
        }
        if ("package.json" in fileNames) {
            val pkg = sampleTextMap.entries.firstOrNull { it.key.endsWith("package.json", ignoreCase = true) }?.value.orEmpty().lowercase(Locale.ROOT)
            when {
                "next" in pkg -> tags += "Next.js"
                "react" in pkg && "vite" in pkg -> tags += "React + Vite"
                "react" in pkg -> tags += "React"
                "vue" in pkg -> tags += "Vue"
                "express" in pkg || "fastify" in pkg || "nestjs" in pkg -> tags += "Node.js API"
                else -> tags += "Node.js / JS"
            }
        }
        if (lowerPaths.any { it.endsWith(".ts") || it.endsWith(".tsx") } && tags.none { "TypeScript" in it || "Next" in it }) {
            tags += "TypeScript"
        }
        if ("pyproject.toml" in fileNames || "requirements.txt" in fileNames || lowerPaths.any { it.endsWith(".py") }) {
            tags += if ("fastapi" in combinedText) "Python FastAPI" else if ("django" in combinedText) "Python Django" else "Python"
        }
        if ("go.mod" in fileNames || lowerPaths.any { it.endsWith(".go") }) {
            tags += "Go"
        }
        if ("cargo.toml" in fileNames || lowerPaths.any { it.endsWith(".rs") }) {
            tags += "Rust"
        }
        if ("dockerfile" in fileNames || "docker-compose.yml" in fileNames || "docker-compose.yaml" in fileNames) {
            tags += "Docker"
        }
        if (lowerPaths.any { it.endsWith(".tf") } || "firebase.json" in fileNames || "firestore.rules" in fileNames) {
            tags += "Infra / Cloud"
        }

        return if (tags.isEmpty()) "Projeto Multilinguagem" else tags.distinct().take(3).joinToString(" · ")
    }

    fun auditProjectFiles(files: List<ProjectSourceFile>): List<ProjectAuditFinding> {
        if (files.isEmpty()) return emptyList()
        val findings = mutableListOf<ProjectAuditFinding>()
        val lowerPaths = files.map { it.relativePath.lowercase(Locale.ROOT) }.toSet()

        if (".gitignore" !in lowerPaths && lowerPaths.none { it.endsWith("/.gitignore") }) {
            findings += ProjectAuditFinding(
                severity = AuditSeverity.WARNING,
                filePath = ".gitignore",
                lineHint = null,
                title = "Ausência de .gitignore na raiz",
                recommendation = "Provisione um .gitignore para impedir commit acidental de .env, chaves, builds e caches."
            )
        }
        if (".env" in lowerPaths && ".env.example" !in lowerPaths) {
            findings += ProjectAuditFinding(
                severity = AuditSeverity.WARNING,
                filePath = ".env",
                lineHint = null,
                title = ".env sem .env.example de referência",
                recommendation = "Crie um .env.example com variáveis sem valores sensíveis para documentar o ambiente."
            )
        }

        var todoCount = 0

        for (file in files) {
            val lowerPath = file.relativePath.lowercase(Locale.ROOT)
            if (lowerPath.endsWith(".example") || lowerPath.endsWith(".md")) continue

            val lines = file.content.lines()
            if (file.lineCount > 500) {
                findings += ProjectAuditFinding(
                    severity = AuditSeverity.INFO,
                    filePath = file.relativePath,
                    lineHint = file.lineCount,
                    title = "Arquivo extenso (${file.lineCount} linhas)",
                    recommendation = "Considere modularizar em responsabilidades menores (<500 linhas) para facilitar manutenção e testes."
                )
            }

            lines.forEachIndexed { idx, line ->
                val lineNum = idx + 1
                val trimmedLine = line.trim()
                if (trimmedLine.startsWith("//") || trimmedLine.startsWith("#")) {
                    if (todoFixmeRegex.containsMatchIn(trimmedLine)) {
                        todoCount++
                    }
                } else if (todoFixmeRegex.containsMatchIn(trimmedLine)) {
                    todoCount++
                }

                for ((label, regex) in secretPatterns) {
                    if (regex.containsMatchIn(line) &&
                        !line.contains("EXAMPLE", ignoreCase = true) &&
                        !line.contains("YOUR_", ignoreCase = true) &&
                        !line.contains("BuildConfig", ignoreCase = false)
                    ) {
                        findings += ProjectAuditFinding(
                            severity = AuditSeverity.CRITICAL,
                            filePath = file.relativePath,
                            lineHint = lineNum,
                            title = label,
                            recommendation = "Mova credenciais para variáveis de ambiente / Secrets e use injeção segura em tempo de build ou execução."
                        )
                        break
                    }
                }

                if (cleartextHttpRegex.containsMatchIn(line) && !trimmedLine.startsWith("//") && !trimmedLine.startsWith("#")) {
                    findings += ProjectAuditFinding(
                        severity = AuditSeverity.WARNING,
                        filePath = file.relativePath,
                        lineHint = lineNum,
                        title = "Endpoint HTTP sem criptografia (cleartext)",
                        recommendation = "Prefira HTTPS para evitar interceptação de tráfego ou falhas de política de rede no Android/iOS."
                    )
                }

                if (sqlConcatRegex.containsMatchIn(line)) {
                    findings += ProjectAuditFinding(
                        severity = AuditSeverity.CRITICAL,
                        filePath = file.relativePath,
                        lineHint = lineNum,
                        title = "Possível concatenação direta em consulta SQL",
                        recommendation = "Substitua interpolação direta por queries parametrizadas / placeholders para evitar SQL Injection."
                    )
                }
            }
        }

        if (todoCount > 0) {
            findings += ProjectAuditFinding(
                severity = AuditSeverity.INFO,
                filePath = "Projeto geral",
                lineHint = null,
                title = "$todoCount marcações TODO/FIXME pendentes",
                recommendation = "Revise os pontos pendentes antes de publicar uma versão de produção."
            )
        }

        return findings
            .sortedBy { it.severity.ordinal }
            .distinctBy { "${it.severity}:${it.filePath}:${it.title}" }
            .take(25)
    }

    fun formatAuditReport(
        projectName: String,
        stack: String,
        files: List<ProjectSourceFile>,
        findings: List<ProjectAuditFinding>
    ): String {
        val totalLines = files.sumOf { it.lineCount }
        val critical = findings.count { it.severity == AuditSeverity.CRITICAL }
        val warnings = findings.count { it.severity == AuditSeverity.WARNING }
        val info = findings.count { it.severity == AuditSeverity.INFO }

        return buildString {
            append("Auditoria de Projeto: $projectName\n")
            append("Stack detectada: $stack\n")
            append("Arquivos analisados: ${files.size} ($totalLines linhas)\n")
            append("Resumo: $critical críticos · $warnings atenções · $info sugestões\n\n")
            if (findings.isEmpty()) {
                append("Nenhum risco estático evidente encontrado. Você pode pedir uma revisão profunda de arquitetura e sugestões com IA.")
            } else {
                findings.take(10).forEach { f ->
                    val loc = if (f.lineHint != null) "${f.filePath}:${f.lineHint}" else f.filePath
                    append("• [${f.severity.labelPt}] $loc — ${f.title}\n")
                    append("  Sugestão: ${f.recommendation}\n")
                }
            }
        }.trim()
    }

    fun buildProjectContextForAi(
        projectName: String,
        stack: String,
        files: List<ProjectSourceFile>,
        findings: List<ProjectAuditFinding>,
        focusedFilePath: String? = null,
        maxPromptChars: Int = 26_000
    ): String {
        val orderedFiles = if (focusedFilePath != null) {
            files.sortedByDescending { it.relativePath == focusedFilePath }
        } else {
            files.sortedByDescending { priorityScore(it.relativePath) }
        }

        return buildString {
            append("Projeto: $projectName\n")
            append("Stack detectada: $stack\n")
            append("Total de arquivos escaneados: ${files.size}\n")
            if (findings.isNotEmpty()) {
                append("\nAchados estáticos locais:\n")
                findings.take(8).forEach { f ->
                    append("- [${f.severity.labelPt}] ${f.filePath}${f.lineHint?.let { ":$it" }.orEmpty()}: ${f.title}\n")
                }
            }
            append("\nEstrutura:\n")
            files.take(35).forEach { append("- ${it.relativePath} (${it.lineCount} linhas)\n") }

            append("\nTrechos de código relevantes:\n")
            var remaining = maxPromptChars - length
            for (file in orderedFiles) {
                if (remaining <= 400) break
                val snippetLimit = minOf(remaining - 80, 4_200)
                val body = if (file.content.length > snippetLimit) {
                    file.content.take(snippetLimit) + "\n// ... [truncado]"
                } else {
                    file.content
                }
                val block = "\n--- ${file.relativePath} ---\n$body\n"
                append(block)
                remaining -= block.length
            }
        }
    }

    private fun priorityScore(path: String): Int {
        val lower = path.lowercase(Locale.ROOT)
        return when {
            lower.endsWith("package.json") || lower.endsWith("build.gradle.kts") || lower.endsWith("pyproject.toml") -> 100
            lower.contains("main") || lower.contains("app") || lower.contains("viewmodel") || lower.contains("server") -> 80
            lower.endsWith("dockerfile") || lower.contains("workflow") || lower.contains("rules") -> 70
            else -> 40
        }
    }

    fun buildTemplateFiles(
        kind: ProvisionTemplateKind,
        projectName: String,
        detectedStack: String,
        files: List<ProjectSourceFile> = emptyList(),
        findings: List<ProjectAuditFinding> = emptyList()
    ): List<ProvisionFileSpec> {
        val safeSlug = projectName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifBlank { "eliza-project" }

        return when (kind) {
            ProvisionTemplateKind.DOCKER_STACK -> buildDockerTemplate(safeSlug, detectedStack)
            ProvisionTemplateKind.GITHUB_ACTIONS_CI -> buildCiTemplate(safeSlug, detectedStack)
            ProvisionTemplateKind.SECURITY_HYGIENE -> buildHygieneTemplate(detectedStack)
            ProvisionTemplateKind.TECH_README -> buildReadmeTemplate(projectName, detectedStack, files, findings)
            ProvisionTemplateKind.STARTER_NODE_TS_API -> buildNodeTsStarter(safeSlug)
            ProvisionTemplateKind.STARTER_PYTHON_FASTAPI -> buildFastApiStarter(safeSlug)
            ProvisionTemplateKind.STARTER_KOTLIN_MODULE -> buildKotlinModuleStarter(safeSlug)
        }
    }

    private fun buildDockerTemplate(slug: String, stack: String): List<ProvisionFileSpec> {
        val lower = stack.lowercase(Locale.ROOT)
        val dockerfile = when {
            "python" in lower -> """
                FROM python:3.12-slim
                WORKDIR /app
                ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
                COPY requirements.txt ./
                RUN pip install --no-cache-dir -r requirements.txt
                COPY . .
                RUN useradd -m appuser && chown -R appuser /app
                USER appuser
                EXPOSE 8000
                CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
            """.trimIndent()

            "go" in lower -> """
                FROM golang:1.23-alpine AS builder
                WORKDIR /src
                COPY go.mod go.sum* ./
                RUN go mod download
                COPY . .
                RUN CGO_ENABLED=0 GOOS=linux go build -o /out/app ./...

                FROM gcr.io/distroless/static-debian12
                COPY --from=builder /out/app /app
                EXPOSE 8080
                USER nonroot:nonroot
                ENTRYPOINT ["/app"]
            """.trimIndent()

            "android" in lower || "kotlin" in lower -> """
                FROM gradle:8.10-jdk17 AS builder
                WORKDIR /workspace
                COPY . .
                RUN ./gradlew assembleDebug --no-daemon || gradle assembleDebug --no-daemon
            """.trimIndent()

            else -> """
                FROM node:20-alpine AS builder
                WORKDIR /app
                COPY package*.json ./
                RUN npm ci
                COPY . .
                RUN npm run build --if-present

                FROM node:20-alpine
                WORKDIR /app
                ENV NODE_ENV=production
                COPY --from=builder /app ./
                USER node
                EXPOSE 3000
                CMD ["npm", "start"]
            """.trimIndent()
        }

        val port = if ("python" in lower) "8000" else if ("go" in lower) "8080" else "3000"
        val compose = """
            services:
              $slug:
                build:
                  context: .
                  dockerfile: Dockerfile
                container_name: $slug
                ports:
                  - "$port:$port"
                env_file:
                  - .env
                restart: unless-stopped
        """.trimIndent()

        val dockerignore = """
            .git
            .env
            node_modules
            dist
            build
            .gradle
            __pycache__
            *.log
        """.trimIndent()

        return listOf(
            ProvisionFileSpec("Dockerfile", dockerfile),
            ProvisionFileSpec("docker-compose.yml", compose),
            ProvisionFileSpec(".dockerignore", dockerignore)
        )
    }

    private fun buildCiTemplate(slug: String, stack: String): List<ProvisionFileSpec> {
        val lower = stack.lowercase(Locale.ROOT)
        val steps = when {
            "android" in lower || "kotlin" in lower -> """
                      - name: Setup JDK 17
                        uses: actions/setup-java@v4
                        with:
                          distribution: temurin
                          java-version: '17'
                      - name: Setup Gradle
                        uses: gradle/actions/setup-gradle@v4
                      - name: Run Unit Tests
                        run: ./gradlew testDebugUnitTest
            """.trimIndent()

            "python" in lower -> """
                      - name: Setup Python 3.12
                        uses: actions/setup-python@v5
                        with:
                          python-version: '3.12'
                      - name: Install dependencies
                        run: pip install -r requirements.txt pytest
                      - name: Run tests
                        run: pytest
            """.trimIndent()

            else -> """
                      - name: Setup Node.js 20
                        uses: actions/setup-node@v4
                        with:
                          node-version: '20'
                          cache: 'npm'
                      - name: Install & Test
                        run: |
                          npm ci
                          npm run build --if-present
                          npm test --if-present
            """.trimIndent()
        }

        val yaml = """
            name: CI - $slug

            on:
              push:
                branches: [ main, master ]
              pull_request:
                branches: [ main, master ]

            jobs:
              verify:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
            $steps
        """.trimIndent()

        return listOf(ProvisionFileSpec(".github/workflows/ci.yml", yaml))
    }

    private fun buildHygieneTemplate(stack: String): List<ProvisionFileSpec> {
        val gitignore = """
            # Ambiente e segredos
            .env
            .env.local
            *.keystore
            *.jks
            local.properties

            # Dependências e builds
            node_modules/
            dist/
            build/
            .gradle/
            __pycache__/
            .venv/
            target/

            # IDE / Sistema
            .idea/
            .DS_Store
            *.log
        """.trimIndent()

        val envExample = """
            # Variáveis de ambiente — nunca commite valores reais aqui
            APP_ENV=development
            PORT=3000
            API_BASE_URL=https://api.exemplo.com
            # SERVICE_API_KEY=
        """.trimIndent()

        val notes = if ("android" in stack.lowercase(Locale.ROOT)) {
            "\nANDROID_KEYSTORE_ALIAS=\n"
        } else {
            ""
        }

        return listOf(
            ProvisionFileSpec(".gitignore", gitignore),
            ProvisionFileSpec(".env.example", envExample + notes)
        )
    }

    private fun buildReadmeTemplate(
        projectName: String,
        detectedStack: String,
        files: List<ProjectSourceFile>,
        findings: List<ProjectAuditFinding>
    ): List<ProvisionFileSpec> {
        val topFiles = files.take(15).joinToString("\n") { "- `${it.relativePath}` (${it.lineCount} linhas)" }
            .ifBlank { "- Estrutura pronta para expansão" }
        val auditSummary = if (findings.isEmpty()) {
            "Nenhum risco crítico detectado na última verificação estática."
        } else {
            findings.take(5).joinToString("\n") { "- **${it.severity.labelPt}** em `${it.filePath}`: ${it.title}" }
        }
        val readme = """
            # $projectName

            > Documentação gerada e provisionada pelo Estúdio de Projetos da ElizaAI.

            ## Stack Detectada
            - **$detectedStack**

            ## Arquivos Principais
            $topFiles

            ## Pontos de Revisão
            $auditSummary

            ## Próximos Passos
            1. Configure suas variáveis de ambiente usando `.env.example` como base.
            2. Execute os testes automatizados antes de publicar.
        """.trimIndent()
        return listOf(ProvisionFileSpec("README.md", readme))
    }

    private fun buildNodeTsStarter(slug: String): List<ProvisionFileSpec> {
        val pkg = """
            {
              "name": "$slug",
              "version": "1.0.0",
              "private": true,
              "type": "module",
              "scripts": {
                "build": "tsc",
                "start": "node dist/server.js",
                "test": "node --test"
              },
              "devDependencies": {
                "typescript": "^5.7.2",
                "@types/node": "^22.10.0"
              }
            }
        """.trimIndent()

        val tsconfig = """
            {
              "compilerOptions": {
                "target": "ES2022",
                "module": "NodeNext",
                "moduleResolution": "NodeNext",
                "outDir": "dist",
                "rootDir": "src",
                "strict": true,
                "esModuleInterop": true
              },
              "include": ["src"]
            }
        """.trimIndent()

        val server = """
            import http from 'node:http';

            const port = Number(process.env.PORT ?? 3000);

            export function createAppServer() {
              return http.createServer((req, res) => {
                if (req.url === '/health' && req.method === 'GET') {
                  res.writeHead(200, { 'Content-Type': 'application/json' });
                  res.end(JSON.stringify({ status: 'ok', service: '$slug' }));
                  return;
                }
                res.writeHead(200, { 'Content-Type': 'application/json' });
                res.end(JSON.stringify({ message: 'API $slug online' }));
              });
            }

            if (import.meta.url === `file://${'$'}{process.argv[1]}`) {
              createAppServer().listen(port, () => {
                console.log(`Server $slug listening on port ${'$'}{port}`);
              });
            }
        """.trimIndent()

        return listOf(
            ProvisionFileSpec("package.json", pkg),
            ProvisionFileSpec("tsconfig.json", tsconfig),
            ProvisionFileSpec("src/server.ts", server),
            ProvisionFileSpec(".env.example", "PORT=3000\n")
        ) + buildDockerTemplate(slug, "Node.js API")
    }

    private fun buildFastApiStarter(slug: String): List<ProvisionFileSpec> {
        val reqs = """
            fastapi>=0.115.0
            uvicorn[standard]>=0.32.0
            pydantic>=2.9.0
        """.trimIndent()

        val mainPy = """
            import os
            from fastapi import FastAPI

            app = FastAPI(title="$slug", version="1.0.0")


            @app.get("/health")
            def health_check():
                return {"status": "ok", "service": "$slug", "env": os.getenv("APP_ENV", "dev")}


            @app.get("/")
            def root():
                return {"message": "Serviço $slug pronto."}
        """.trimIndent()

        return listOf(
            ProvisionFileSpec("requirements.txt", reqs),
            ProvisionFileSpec("app/__init__.py", ""),
            ProvisionFileSpec("app/main.py", mainPy),
            ProvisionFileSpec(".env.example", "APP_ENV=development\nPORT=8000\n")
        ) + buildDockerTemplate(slug, "Python FastAPI")
    }

    private fun buildKotlinModuleStarter(slug: String): List<ProvisionFileSpec> {
        val classPrefix = slug.split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }
            .ifBlank { "Feature" }

        val vmCode = """
            package com.example.feature

            import androidx.lifecycle.ViewModel
            import kotlinx.coroutines.flow.MutableStateFlow
            import kotlinx.coroutines.flow.StateFlow
            import kotlinx.coroutines.flow.asStateFlow
            import kotlinx.coroutines.flow.update

            data class ${classPrefix}UiState(
                val isLoading: Boolean = false,
                val items: List<String> = emptyList(),
                val errorMessage: String? = null
            )

            class ${classPrefix}ViewModel : ViewModel() {
                private val _uiState = MutableStateFlow(${classPrefix}UiState())
                val uiState: StateFlow<${classPrefix}UiState> = _uiState.asStateFlow()

                fun refresh() {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                }
            }
        """.trimIndent()

        return listOf(
            ProvisionFileSpec("feature/${classPrefix}ViewModel.kt", vmCode)
        )
    }

    fun normalizeGithubRepoSlug(input: String): String? {
        val cleaned = input.trim()
            .removeSuffix("/")
            .removeSuffix(".git")
            .replace(Regex("^https?://(?:www\\.)?github\\.com/"), "")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        val validPart = Regex("^[A-Za-z0-9._-]+$")
        if (!validPart.matches(owner) || !validPart.matches(repo)) return null
        return "$owner/$repo"
    }

    suspend fun fetchPublicGithubProject(
        repoInput: String,
        maxFiles: Int = 26
    ): Result<Triple<String, String, List<ProjectSourceFile>>> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = normalizeGithubRepoSlug(repoInput)
                ?: throw IllegalArgumentException("Informe um repositório no formato usuario/repositorio ou link do GitHub.")

            val metaJson = httpGet("https://api.github.com/repos/$slug")
            val metaObj = JSONObject(metaJson)
            val branch = metaObj.optString("default_branch", "main").ifBlank { "main" }

            val treeJson = httpGet("https://api.github.com/repos/$slug/git/trees/$branch?recursive=1")
            val treeArray = JSONObject(treeJson).optJSONArray("tree")
                ?: throw IllegalStateException("Não foi possível listar a árvore de arquivos do repositório.")

            val candidatePaths = mutableListOf<String>()
            for (i in 0 until treeArray.length()) {
                val entry = treeArray.optJSONObject(i) ?: continue
                if (entry.optString("type") != "blob") continue
                val path = entry.optString("path").ifBlank { continue }
                val size = entry.optLong("size", 0L)
                if (size > 90_000L) continue
                if (shouldSkipProjectPath(path) || !isTextCodePath(path)) continue
                candidatePaths += path
            }

            val prioritized = candidatePaths
                .sortedByDescending { priorityScore(it) }
                .take(maxFiles)

            val downloaded = mutableListOf<ProjectSourceFile>()
            var totalChars = 0
            for (path in prioritized) {
                if (totalChars >= 120_000) break
                val rawUrl = "https://raw.githubusercontent.com/$slug/$branch/$path"
                val content = runCatching { httpGet(rawUrl) }.getOrNull() ?: continue
                val clipped = if (content.length > 24_000) content.take(24_000) else content
                totalChars += clipped.length
                downloaded += ProjectSourceFile(
                    relativePath = path,
                    content = clipped,
                    sizeBytes = clipped.toByteArray().size.toLong(),
                    lineCount = clipped.lines().size
                )
            }

            if (downloaded.isEmpty()) {
                throw IllegalStateException("Nenhum arquivo de código legível encontrado em $slug.")
            }

            val stack = detectStack(
                paths = downloaded.map { it.relativePath },
                sampleTextMap = downloaded.take(6).associate { it.relativePath to it.content }
            )
            Triple(slug, stack, downloaded)
        }
    }

    private fun shouldSkipProjectPath(path: String): Boolean {
        val segments = path.split('/')
        return segments.any { seg ->
            seg in setOf(
                ".git", "node_modules", "build", ".gradle", "dist", ".next",
                "target", "__pycache__", ".venv", "venv", ".idea", "pods"
            )
        }
    }

    private fun isTextCodePath(path: String): Boolean {
        val fileName = path.substringAfterLast('/').lowercase(Locale.ROOT)
        if (fileName in setOf("dockerfile", "makefile", ".gitignore", ".env.example", "procfile", "license")) {
            return true
        }
        val ext = fileName.substringAfterLast('.', "")
        return ext in setOf(
            "kt", "kts", "java", "ts", "tsx", "js", "jsx", "py", "go", "rs",
            "dart", "rb", "php", "c", "cpp", "h", "cs", "swift", "vue", "svelte",
            "json", "yaml", "yml", "toml", "xml", "gradle", "properties", "md",
            "sh", "sql", "html", "css", "scss", "tf", "rules"
        )
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "ElizaAI-ProjectStudio")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("GitHub retornou HTTP $code para esta consulta.")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }
}
