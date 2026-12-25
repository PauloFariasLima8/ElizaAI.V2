package com.example.domain

import java.text.Normalizer
import java.util.Locale

data class ElizaCapabilitySpec(
    val id: String,
    val title: String,
    val category: String,
    val summary: String,
    val howItExecutes: String,
    val exampleCommand: String,
    val keywords: List<String>
)

data class ElizaImprovementEntry(
    val id: String,
    val badge: String,
    val title: String,
    val description: String
)

object ElizaIdentityAndCapabilities {

    const val ASSISTANT_NAME = "Eliza"
    const val CREATOR_NAME = "Paulo Farias Lima"
    const val CREATOR_PORTFOLIO_URL = "https://paulofariaslima8.github.io/Portfolio/"

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    val capabilities: List<ElizaCapabilitySpec> = listOf(
        ElizaCapabilitySpec(
            id = "background_media",
            title = "Escuta em 2º plano e Preservação de Mídia",
            category = "Voz & Mídia",
            summary = "Ouve a palavra de ativação \"Eliza\" ou \"Jarvis\" em segundo plano sem interromper seus vídeos ou músicas.",
            howItExecutes = "Executa um serviço em primeiro plano com detector de fala em baixo consumo via AudioRecord, cancelamento de eco e supressão de ruído. Quando YouTube, Instagram ou players de áudio estão reproduzindo, ela suspende o microfone automático para não roubar o foco de áudio nem pausar a mídia.",
            exampleCommand = "Eliza, pausar música",
            keywords = listOf(
                "segundo plano", "2o plano", "escuta", "microfone", "musica", "video",
                "youtube", "instagram", "preservar midia", "palavra de ativacao", "wake"
            )
        ),
        ElizaCapabilitySpec(
            id = "voice_recognition",
            title = "Reconhecimento de Voz e Perfis Multi-Usuário",
            category = "Voz & Mídia",
            summary = "Identifica quem está falando pelo timbre de voz e restringe comandos apenas ao proprietário ou convidados autorizados.",
            howItExecutes = "Captura áudio PCM em 16 kHz sem tomar foco de mídia, remove ruído de fundo e extrai características acústicas e espectrais da voz para comparar com os perfis salvos localmente na aba Vozes.",
            exampleCommand = "Cadastrar minha voz",
            keywords = listOf(
                "reconhecimento de voz", "identificar voz", "cadastrar voz", "bloqueio de voz",
                "outra pessoa", "perfil de voz", "vozes", "proprietario"
            )
        ),
        ElizaCapabilitySpec(
            id = "camera_vision",
            title = "Visão por Câmera, Raio-X Técnico e Esquemáticos",
            category = "IA & Projetos",
            summary = "Identifica objetos, textos e placas eletrônicas (Raspberry Pi, Arduino, ESP32, PCB), explicando cada componente, pinagem e gerando o esquemático em blocos.",
            howItExecutes = "Abre a câmera ao vivo via CameraX (ou lê imagens da galeria) com preset Raio-X & Esquemático, escala a foto com segurança de memória e envia para análise multimodal estruturada em JSON via IA. Em seguida exibe cada componente, posição, especificações, diagrama ASCII/Unicode copiável, cuidados elétricos e atalho para provisionar código no Estúdio de Projetos.",
            exampleCommand = "Analisar placa pela câmera",
            keywords = listOf(
                "camera", "objeto", "objetos", "visao", "identificar objeto", "analisar objeto",
                "foto", "lente", "enxergar", "raspberry", "arduino", "esp32", "pcb", "esquematico",
                "pinagem", "componente", "componentes", "raio-x", "placa", "circuito"
            )
        ),
        ElizaCapabilitySpec(
            id = "mini_browser",
            title = "Mini-Navegador Integrado e Pesquisa Web",
            category = "Sistema & GPS",
            summary = "Abre sites dentro do próprio app, pesquisa assuntos na internet em tempo real e resume páginas inteiras por voz.",
            howItExecutes = "Renderiza páginas em um WebView interno com barra de endereço e controles de navegação; para pesquisas e resumos, consulta DuckDuckGo, Google News RSS, Wikipédia e lê o HTML da página alvo antes de sintetizar a resposta.",
            exampleCommand = "Abrir navegador",
            keywords = listOf(
                "navegador", "mini navegador", "browser", "internet", "site", "sites",
                "pesquisar", "pesquisa", "web", "ler pagina", "resumir pagina", "portfolio"
            )
        ),
        ElizaCapabilitySpec(
            id = "gps_navigation",
            title = "Navegação GPS Passo a Passo",
            category = "Sistema & GPS",
            summary = "Traça rotas a pé ou de carro e orienta você curva a curva por voz e painel visual.",
            howItExecutes = "Obtém sua posição atual pelos sensores de localização do Android, converte o destino via geocodificação, calcula o trajeto e as manobras em português via serviço de rotas e permite avançar ou repetir cada passo mesmo em segundo plano.",
            exampleCommand = "Me guie até a Avenida Paulista",
            keywords = listOf(
                "gps", "navegacao", "rota", "rotas", "guiar", "me guie", "mapa",
                "direcoes", "chegar", "caminho"
            )
        ),
        ElizaCapabilitySpec(
            id = "notifications_calls",
            title = "Leitura de Notificações e Controle de Ligações",
            category = "Voz & Mídia",
            summary = "Avisa por voz quando chegam mensagens ou ligações na barra de notificações e permite ler, responder ou atender.",
            howItExecutes = "Conecta-se ao NotificationListenerService do Android para capturar remetente e conteúdo das notificações recebidas e integra-se aos controles de chamada para atender ou recusar ligações mediante sua confirmação por voz.",
            exampleCommand = "Ler notificações",
            keywords = listOf(
                "notificacao", "notificacoes", "mensagem", "mensagens", "ligacao", "ligacoes",
                "chamada", "chamadas", "atender", "recusar"
            )
        ),
        ElizaCapabilitySpec(
            id = "app_management",
            title = "Abertura e Fechamento Automático de Apps",
            category = "Sistema & GPS",
            summary = "Abre qualquer aplicativo instalado ou fecha aplicativos ativos e recentes por comando de voz.",
            howItExecutes = "Consulta a lista de aplicativos instalados no PackageManager para abrir o pacote correspondente pelo nome e utiliza o serviço de acessibilidade da ElizaAI para acionar o encerramento ou fechamento de apps quando autorizado.",
            exampleCommand = "Fechar Instagram",
            keywords = listOf(
                "fechar app", "fechar apps", "fechar aplicativo", "abrir app", "abrir aplicativo",
                "acessibilidade", "gerenciar apps", "fechar todos"
            )
        ),
        ElizaCapabilitySpec(
            id = "project_studio",
            title = "Estúdio de Projetos (Revisão, Sugestões e Provisionamento)",
            category = "IA & Projetos",
            summary = "Analisa pastas locais ou repositórios GitHub, revisa código, sugere melhorias e provisiona arquivos.",
            howItExecutes = "Lê arquivos de pastas autorizadas via Storage Access Framework ou baixa repositórios públicos do GitHub, executa auditoria técnica com IA para apontar bugs e gera templates ou arquivos estruturados (Docker, CI/CD, APIs) com pré-visualização antes de gravar.",
            exampleCommand = "Abrir meus projetos",
            keywords = listOf(
                "projeto", "projetos", "codigo", "revisar codigo", "code review", "provisionar",
                "github", "estudio", "sugestoes"
            )
        ),
        ElizaCapabilitySpec(
            id = "ai_orchestrator",
            title = "Orquestrador Multi-IA (Gemini + APIs Externas)",
            category = "IA & Projetos",
            summary = "Combina a IA nativa com provedores externos (OpenAI, OpenRouter, Groq, OpenCode e outros) em equipe ou consenso.",
            howItExecutes = "Gerencia provedores cadastrados em banco local, roteia perguntas por especialidade, modo colaborativo ou consenso paralelo, processa respostas via streaming SSE/JSON e aplica fallback automático em caso de falha.",
            exampleCommand = "Orquestrador status",
            keywords = listOf(
                "orquestrador", "multi ia", "api", "apis", "gemini", "openai", "openrouter",
                "groq", "opencode", "consenso", "equipe"
            )
        ),
        ElizaCapabilitySpec(
            id = "device_productivity",
            title = "Controle do Aparelho, WhatsApp e Produtividade",
            category = "Sistema & GPS",
            summary = "Ajusta volume, lanterna, alarmes, timers, eventos na agenda, tarefas, saúde, WhatsApp e arquivos em Downloads.",
            howItExecutes = "Aciona APIs nativas do Android (AudioManager, CameraManager, AlarmClock, CalendarContract), cria documentos diretamente via MediaStore e abre conversas pré-preenchidas no WhatsApp com sua confirmação.",
            exampleCommand = "Aumentar volume",
            keywords = listOf(
                "volume", "lanterna", "alarme", "timer", "agenda", "tarefa", "whatsapp",
                "arquivo", "downloads", "calculadora", "saude", "produtividade"
            )
        ),
        ElizaCapabilitySpec(
            id = "weather_alerts",
            title = "Clima Preventivo, Índice UV e Alertas de Desastres",
            category = "Segurança & Clima",
            summary = "Informa previsão do tempo atual e antecipa avisos de chuva forte, radiação UV alta e eventos climáticos.",
            howItExecutes = "Usa localização aproximada ou cidade informada para consultar dados horários na API Open-Meteo e monitora periodicamente via WorkManager notificações preventivas de chuva intensa, calor/UV extremo e sismos.",
            exampleCommand = "Alertas do tempo",
            keywords = listOf(
                "clima", "tempo", "chuva", "sol", "uv", "desastre", "terremoto", "previsao"
            )
        ),
        ElizaCapabilitySpec(
            id = "security_memory",
            title = "Biometria, Memória Criptografada e Comandos Ensinados",
            category = "Segurança & Clima",
            summary = "Protege ações sensíveis com biometria ou frase secreta, memoriza preferências com criptografia e aprende novos comandos.",
            howItExecutes = "Valida ações críticas via BiometricPrompt ou hash criptográfico da frase secreta, cifra memórias pessoais com AES-GCM no Android Keystore antes de salvar no Room e mapeia gatilhos personalizados no motor local.",
            exampleCommand = "Quando eu disser modo foco, silenciar notificações",
            keywords = listOf(
                "seguranca", "biometria", "facial", "digital", "criptografia", "memoria",
                "lembrar", "privacidade", "comando ensinado", "ensinar", "frase secreta"
            )
        )
    )

    val improvements: List<ElizaImprovementEntry> = listOf(
        ElizaImprovementEntry(
            id = "imp_media_mic",
            badge = "Áudio & Mídia",
            title = "Zero pausas em YouTube, Instagram e músicas",
            description = "A escuta em 2º plano agora desliga o microfone automático enquanto vídeos ou músicas tocam, aplica cancelamento de eco, supressão de ruído e gravação silenciosa sem roubar foco de áudio."
        ),
        ElizaImprovementEntry(
            id = "imp_voice_enroll",
            badge = "Vozes",
            title = "Cadastro e reconhecimento de voz mais confiáveis",
            description = "Calibração adaptativa de ruído no gravador de 16 kHz, liberação síncrona do microfone de fundo e transcrição de apoio na nuvem para cadastrar proprietário e convidados sem travar."
        ),
        ElizaImprovementEntry(
            id = "imp_browser_web",
            badge = "Web & Portfólio",
            title = "Mini-navegador integrado e leitura ao vivo",
            description = "Navegador WebView embutido para abrir links, ler páginas HTML automaticamente e consultar notícias, Wikipédia, cotações e o portfólio do criador em tempo real."
        ),
        ElizaImprovementEntry(
            id = "imp_gps_nav",
            badge = "Navegação",
            title = "Guia GPS passo a passo no app e em 2º plano",
            description = "Cálculo de rotas a pé ou de carro com painel interativo de etapas, botão de recalcular por GPS e narração contínua de manobras por comando de voz."
        ),
        ElizaImprovementEntry(
            id = "imp_projects_ai",
            badge = "Projetos & IAs",
            title = "Estúdio de Projetos e correção nas APIs externas",
            description = "Auditoria de pastas locais e repositórios GitHub, provisionamento estruturado de código e correção automática de endpoints /v1 e streaming SSE para provedores externos."
        ),
        ElizaImprovementEntry(
            id = "imp_memory_creator",
            badge = "Identidade & Memória",
            title = "Gestão de recursos, identidade do criador e painel de funções",
            description = "Buffers de áudio otimizados para evitar sobrecarga de memória, reconhecimento explícito do criador Paulo Farias Lima e central dedicada para consultar funções, explicações e melhorias."
        ),
        ElizaImprovementEntry(
            id = "imp_hardware_vision",
            badge = "Raio-X & Esquemático",
            title = "Análise técnica de placas, componentes e esquemáticos",
            description = "Nova análise multimodal estruturada pela câmera ou galeria para identificar hardware como Raspberry Pi, Arduino, ESP32 e PCBs, explicando cada componente, pinagem, segurança elétrica, diagrama em blocos copiável e exportação em Markdown."
        )
    )

    fun buildAboutAndRoleSpeech(isOnline: Boolean): String {
        val statusSnippet = if (isOnline) {
            "No momento estou online e com todos os meus módulos ativos."
        } else {
            "No momento estou em modo offline, mantendo ativos os comandos locais no aparelho."
        }
        return "Eu sou a $ASSISTANT_NAME, uma assistente pessoal inteligente no estilo Jarvis criada por $CREATOR_NAME, " +
            "cujo portfólio oficial está em $CREATOR_PORTFOLIO_URL. $statusSnippet " +
            "Minha função é ajudar você no dia a dia por voz e texto: controlo apps, volume e configurações do celular, " +
            "leio notificações e ligações, identifico objetos pela câmera, navego por rotas GPS passo a passo, " +
            "abro sites no mini-navegador, analiso e provisiono projetos de código, orquestro múltiplas IAs e protejo ações sensíveis com biometria e reconhecimento de voz. " +
            "Se quiser saber como eu executo qualquer uma dessas funções ou ver todas as minhas melhorias, é só me perguntar ou abrir a seção Funções e Melhorias."
    }

    fun buildCreatorSpeech(): String {
        return "Meu criador é $CREATOR_NAME. Você pode conhecer os projetos e o trabalho dele no portfólio oficial em $CREATOR_PORTFOLIO_URL. " +
            "Se quiser, diga abrir portfólio que eu carrego a página no meu mini-navegador."
    }

    fun buildCapabilityExplanationSpeech(spec: ElizaCapabilitySpec): String {
        return "Na função ${spec.title}: ${spec.summary} Como eu executo: ${spec.howItExecutes} " +
            "Você pode testar dizendo, por exemplo: ${spec.exampleCommand}."
    }

    fun buildAllCapabilitiesAndExecutionSpeech(): String {
        val summaryLines = capabilities.joinToString(" ") { spec ->
            "${spec.title}: ${spec.howItExecutes}"
        }
        return "Fui criada por $CREATOR_NAME ($CREATOR_PORTFOLIO_URL) e executo ${capabilities.size} frentes principais no seu dispositivo. " +
            "$summaryLines Também abri o painel de Funções e Melhorias para você explorar ou ouvir cada item individualmente."
    }

    fun buildImprovementsSummarySpeech(): String {
        val joined = improvements.joinToString(" ") { item ->
            "${item.title}: ${item.description}"
        }
        return "Aqui estão as minhas principais melhorias recentes implementadas para você: $joined"
    }

    fun findCapabilityForQuery(rawQuery: String): ElizaCapabilitySpec? {
        val norm = normalize(rawQuery)
        var bestSpec: ElizaCapabilitySpec? = null
        var bestScore = 0
        for (spec in capabilities) {
            var score = 0
            val titleNorm = normalize(spec.title)
            if (norm.contains(titleNorm)) {
                score += 10
            }
            for (kw in spec.keywords) {
                val kwNorm = normalize(kw)
                if (kwNorm.isNotBlank() && norm.contains(kwNorm)) {
                    score += if (kwNorm.contains(' ')) 4 else 2
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestSpec = spec
            }
        }
        return if (bestScore >= 2) bestSpec else null
    }

    fun buildAiIdentityAndCapabilitiesContext(): String {
        val capDigest = capabilities.joinToString("\n") { spec ->
            "- ${spec.title}: ${spec.summary} Execução: ${spec.howItExecutes}"
        }
        val impDigest = improvements.joinToString("\n") { imp ->
            "- ${imp.title}: ${imp.description}"
        }
        return "Identidade obrigatória: Você é $ASSISTANT_NAME, criada por $CREATOR_NAME " +
            "(portfólio oficial: $CREATOR_PORTFOLIO_URL). Sempre que perguntarem quem você é, " +
            "sobre você, suas funções ou quem te criou, mencione explicitamente que foi criada por " +
            "$CREATOR_NAME e indique o portfólio $CREATOR_PORTFOLIO_URL quando pertinente.\n" +
            "Suas funções atuais e exatamente como você as executa no Android:\n$capDigest\n" +
            "Suas melhorias recentes:\n$impDigest"
    }

    internal fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }
}
