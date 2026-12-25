package com.example

import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.LongTermMemoryParser
import com.example.domain.isSensitiveAction
import com.example.security.ElizaCryptoManager
import com.example.service.CapturedNotificationItem
import com.example.service.ElizaNotificationHub
import com.example.system.DeviceWeatherService
import com.example.system.HourlyForecastPoint
import com.example.system.WeatherAlertItem
import com.example.system.WeatherAlertSeverity
import com.example.system.WeatherAlertType
import com.example.files.ProjectSourceFile
import com.example.projects.AuditSeverity
import com.example.projects.ProjectWorkspaceEngine
import com.example.projects.ProvisionTemplateKind
import com.example.voice.EnrolledVoiceCandidate
import com.example.voice.SpeakerMatchResult
import com.example.voice.SpeakerRecognitionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ExtendedFeaturesTest {

    @Test
    fun extractsLongTermPreferencesAndProfile() {
        val namePref = LongTermMemoryParser.extractPreferenceOrProfile("Meu nome é Lucas")
        assertNotNull(namePref)
        assertEquals("Perfil", namePref?.category)
        assertEquals("Nome do usuário", namePref?.key)
        assertEquals("Lucas", namePref?.value)

        val altNamePref = LongTermMemoryParser.extractPreferenceOrProfile("Eu me chamo Mariana")
        assertNotNull(altNamePref)
        assertEquals("Mariana", altNamePref?.value)

        val rememberNamePref = LongTermMemoryParser.extractPreferenceOrProfile("Lembre que meu nome é Rafael")
        assertNotNull(rememberNamePref)
        assertEquals("Rafael", rememberNamePref?.value)

        val cityPref = LongTermMemoryParser.extractPreferenceOrProfile("Eu moro em Curitiba")
        assertNotNull(cityPref)
        assertEquals("Localização", cityPref?.category)
        assertEquals("Cidade", cityPref?.key)
        assertEquals("Curitiba", cityPref?.value)

        val stylePref = LongTermMemoryParser.extractPreferenceOrProfile("Eu prefiro respostas objetivas e diretas")
        assertNotNull(stylePref)
        assertEquals("Preferência", stylePref?.category)

        // Teaching commands or questions must not pollute passive long-term memory
        assertNull(LongTermMemoryParser.extractPreferenceOrProfile("Quando eu disser modo estudo, abrir Spotify"))
        assertNull(LongTermMemoryParser.extractPreferenceOrProfile("Moro em São Paulo?"))
        assertNull(LongTermMemoryParser.extractPreferenceOrProfile("Qual é o meu nome?"))
    }

    @Test
    fun remembersAndRecallsUserNameInGreetingsAndCommands() {
        val greetingWithName = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "oi",
            aiEnabled = true,
            isOnline = true,
            userName = "Lucas"
        )
        assertTrue(greetingWithName?.responseText?.contains("Lucas") == true)

        val recallWithName = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "qual é o meu nome?",
            aiEnabled = false,
            isOnline = false,
            userName = "Lucas"
        )
        assertEquals(ElizaAction.RecallUserName, recallWithName?.action)
        assertTrue(recallWithName?.responseText?.contains("Lucas") == true)
    }

    @Test
    fun parsesWeatherAlertsAndNotificationsAndCallCommands() {
        val alertCmd = ElizaCommandEngine.tryHandleCommand("tem alerta de chuva?", aiEnabled = false, isOnline = true)
        assertTrue(alertCmd?.action is ElizaAction.CheckWeatherAlerts)

        val sunCmd = ElizaCommandEngine.tryHandleCommand("como está o índice uv e sol forte?", aiEnabled = false, isOnline = true)
        assertTrue(sunCmd?.action is ElizaAction.CheckWeatherAlerts)

        val readNotifs = ElizaCommandEngine.tryHandleCommand("ler minhas notificações", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ReadNotifications, readNotifs?.action)

        val readMsg = ElizaCommandEngine.tryHandleCommand("ouvir mensagem", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ReadLatestMessage, readMsg?.action)

        val answerCall = ElizaCommandEngine.tryHandleCommand("atender ligação", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.AnswerCall, answerCall?.action)

        val rejectCall = ElizaCommandEngine.tryHandleCommand("recusar ligação", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.RejectCall, rejectCall?.action)

        val replyMsg = ElizaCommandEngine.tryHandleCommand("responder dizendo já estou chegando", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ReplyNotification("já estou chegando"), replyMsg?.action)
    }

    @Test
    fun evaluatesAdvanceRainStrongSunAndDisasterAlerts() {
        val hourly = listOf(
            HourlyForecastPoint(
                timeIso = "2026-12-07T14:00",
                precipitationProbability = 80,
                precipitationMm = 1.6,
                uvIndex = 9.5,
                weatherCode = 61,
                windGustsKmh = 62.0,
                apparentTempC = 36.0
            )
        )
        val disaster = WeatherAlertItem(
            type = WeatherAlertType.NATURAL_DISASTER,
            severity = WeatherAlertSeverity.CRITICAL,
            title = "Alerta sísmico",
            message = "Terremoto detectado."
        )

        val alerts = DeviceWeatherService.evaluateProactiveSafetyAlerts(
            locationLabel = "São Paulo",
            currentTempC = 32.0,
            currentFeelsLikeC = 35.5,
            currentPrecipMm = 0.0,
            currentWeatherCode = 1,
            todayUvMax = 9.5,
            upcomingHours = hourly,
            extraDisasterAlert = disaster
        )

        val types = alerts.map { it.type }.toSet()
        assertTrue(WeatherAlertType.RAIN_COMING in types)
        assertTrue(WeatherAlertType.STRONG_SUN_UV in types)
        assertTrue(WeatherAlertType.EXTREME_HEAT in types)
        assertTrue(WeatherAlertType.HIGH_WIND in types)
        assertTrue(WeatherAlertType.NATURAL_DISASTER in types)
    }

    @Test
    fun parsesHardwareIoTMultimodalAndControlCenterCommands() {
        val videoCmd = ElizaCommandEngine.tryHandleCommand("analisar vídeo", aiEnabled = true, isOnline = true)
        assertTrue(videoCmd?.action is ElizaAction.PickVideo)

        val screenCmd = ElizaCommandEngine.tryHandleCommand("analisar captura de tela", aiEnabled = true, isOnline = true)
        assertTrue(screenCmd?.action is ElizaAction.PickImage)

        val torchOn = ElizaCommandEngine.tryHandleCommand("ligar lanterna", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFlashlight(true), torchOn?.action)

        val torchOff = ElizaCommandEngine.tryHandleCommand("desligar a lanterna", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFlashlight(false), torchOff?.action)

        val alarm = ElizaCommandEngine.tryHandleCommand("definir alarme para as 07:30", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.SetAlarm(7, 30), alarm?.action)

        val timer = ElizaCommandEngine.tryHandleCommand("timer de 5 minutos", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.StartTimer(300), timer?.action)

        val dial = ElizaCommandEngine.tryHandleCommand("ligar para 11999990000", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.DialPhone("11999990000"), dial?.action)

        val iot = ElizaCommandEngine.tryHandleCommand("ligar luz da sala", aiEnabled = true, isOnline = true)
        assertEquals(ElizaAction.ControlSmartDevice("luz da sala", true), iot?.action)

        val center = ElizaCommandEngine.tryHandleCommand("abrir central de privacidade", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.OpenControlCenter, center?.action)
    }

    @Test
    fun parsesProductivityNavigationMusicAndHealthCommands() {
        val taskCmd = ElizaCommandEngine.tryHandleCommand("adicionar tarefa comprar café", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.AddTask("comprar café"), taskCmd?.action)

        val navCmd = ElizaCommandEngine.tryHandleCommand("navegar para Av Paulista", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.NavigateGps("Av Paulista"), navCmd?.action)

        val musicCmd = ElizaCommandEngine.tryHandleCommand("tocar jazz no spotify", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.PlayMusic("jazz no spotify"), musicCmd?.action)

        val transCmd = ElizaCommandEngine.tryHandleCommand("traduzir bom dia para inglês", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.TranslateQuery("bom dia", "inglês"), transCmd?.action)

        val healthCmd = ElizaCommandEngine.tryHandleCommand("registrar agua 500ml", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.LogHealth("Saúde", "500ml", 1f), healthCmd?.action)

        val focusCmd = ElizaCommandEngine.tryHandleCommand("ativar modo foco", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFocusMode(true, 30), focusCmd?.action)
    }

    @Test
    fun identifiesSensitiveActionsAccurately() {
        assertTrue(ElizaAction.SendWhatsApp("João", "oi").isSensitiveAction())
        assertTrue(ElizaAction.CreateFile("a.txt", "b", null).isSensitiveAction())
        assertTrue(ElizaAction.ClearHistory.isSensitiveAction())
        assertTrue(ElizaAction.DialPhone("1234").isSensitiveAction())
        assertTrue(ElizaAction.ControlSmartDevice("portão", true).isSensitiveAction())

        assertFalse(ElizaAction.ToggleFlashlight(true).isSensitiveAction())
        assertFalse(ElizaAction.SystemDiagnostics.isSensitiveAction())
        assertFalse(ElizaAction.CheckWeather("Curitiba", false).isSensitiveAction())
        assertFalse((null as ElizaAction?).isSensitiveAction())
    }

    @Test
    fun enforcesLocalPrivacyOfflineBehavior() {
        val weatherBlocked = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "como está o clima hoje",
            aiEnabled = false,
            isOnline = false
        )
        assertTrue(weatherBlocked?.action is ElizaAction.OpenUrl)
        assertTrue(weatherBlocked?.autoLaunchWhenOnlineOnly == true)

        val localMathWorks = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "25% de 400",
            aiEnabled = false,
            isOnline = false
        )
        assertNotNull(localMathWorks)
        assertTrue(localMathWorks?.responseText?.contains("100") == true)
    }

    @Test
    fun verifiesDefaultVoicePassphraseAndNormalization() {
        assertEquals("confirmar acao", ElizaCryptoManager.normalizePassphrase("  Confirmar Ação  "))
        assertTrue(ElizaCryptoManager.verifyVoicePassphrase("Confirmar", "", ""))
        assertTrue(ElizaCryptoManager.verifyVoicePassphrase("sim confirmar", "", ""))
        assertFalse(ElizaCryptoManager.verifyVoicePassphrase("abrir spotify", "", ""))
    }

    @Test
    fun formatsStatusBarNotificationAnnouncementsWithHonorifics() {
        val messageItem = CapturedNotificationItem(
            key = "msg-1",
            packageName = "com.whatsapp",
            appName = "WhatsApp",
            sender = "Rita",
            messageText = "Oi Paulo, tudo bem?",
            timestamp = 1000L,
            isCall = false,
            isMessage = true,
            contentIntent = null,
            answerIntent = null,
            declineIntent = null,
            replyAction = null
        )
        assertEquals(
            "Senhor Paulo, você recebeu uma mensagem de Rita no WhatsApp. Deseja que eu a leia?",
            ElizaNotificationHub.buildAnnouncementPrompt(messageItem, "Paulo")
        )
        assertEquals(
            "Senhor Marcos, você recebeu uma mensagem de Rita no WhatsApp. Deseja que eu a leia?",
            ElizaNotificationHub.buildAnnouncementPrompt(messageItem, "Senhor Marcos")
        )
        assertEquals(
            "Você recebeu uma mensagem de Rita no WhatsApp. Deseja que eu a leia?",
            ElizaNotificationHub.buildAnnouncementPrompt(messageItem, null)
        )

        val callItem = CapturedNotificationItem(
            key = "call-1",
            packageName = "com.google.android.dialer",
            appName = "Telefone",
            sender = "Ana",
            messageText = "Chamada recebida",
            timestamp = 2000L,
            isCall = true,
            isMessage = false,
            contentIntent = null,
            answerIntent = null,
            declineIntent = null,
            replyAction = null
        )
        assertEquals(
            "Senhor Paulo, você está recebendo uma ligação de Ana pelo Telefone. Deseja que eu atenda?",
            ElizaNotificationHub.buildAnnouncementPrompt(callItem, "Paulo")
        )
    }

    @Test
    fun parsesConversationalNotificationFollowUpDecisions() {
        assertEquals(
            ElizaNotificationHub.NotificationFollowUpDecision.ACCEPT,
            ElizaNotificationHub.parseFollowUpDecision("Sim, pode ler!")
        )
        assertEquals(
            ElizaNotificationHub.NotificationFollowUpDecision.ACCEPT,
            ElizaNotificationHub.parseFollowUpDecision("desejo")
        )
        assertEquals(
            ElizaNotificationHub.NotificationFollowUpDecision.ACCEPT,
            ElizaNotificationHub.parseFollowUpDecision("atenda por favor")
        )
        assertEquals(
            ElizaNotificationHub.NotificationFollowUpDecision.DECLINE,
            ElizaNotificationHub.parseFollowUpDecision("Não, obrigado")
        )
        assertEquals(
            ElizaNotificationHub.NotificationFollowUpDecision.DECLINE,
            ElizaNotificationHub.parseFollowUpDecision("recusar")
        )
    }

    @Test
    fun extractsSpokenNamesForVoiceEnrollment() {
        assertEquals("Paulo", SpeakerRecognitionEngine.extractSpokenName("Meu nome é Paulo"))
        assertEquals("Rita", SpeakerRecognitionEngine.extractSpokenName("Olá Eliza, eu sou a Rita"))
        assertEquals("Ana Clara", SpeakerRecognitionEngine.extractSpokenName("Pode me chamar de Ana Clara"))
        assertEquals("Lucas", SpeakerRecognitionEngine.extractSpokenName("Lucas, cadastrar minha voz"))
    }

    @Test
    fun identifiesDistinctSyntheticSpeakersAndRejectsSilence() {
        fun synthVoice(f0Hz: Double, formantBoostHz: Double, durationMs: Int = 1800): ShortArray {
            val total = (SpeakerRecognitionEngine.SAMPLE_RATE * durationMs) / 1000
            return ShortArray(total) { i ->
                val t = i.toDouble() / SpeakerRecognitionEngine.SAMPLE_RATE
                val s = 0.45 * sin(2.0 * PI * f0Hz * t) +
                    0.25 * sin(2.0 * PI * (f0Hz * 2.0) * t) +
                    0.20 * sin(2.0 * PI * formantBoostHz * t) +
                    0.10 * sin(2.0 * PI * (formantBoostHz * 1.45) * t)
                (s * 12000.0).toInt().coerceIn(-32767, 32767).toShort()
            }
        }

        val pauloEnroll = synthVoice(f0Hz = 115.0, formantBoostHz = 520.0)
        val ritaEnroll = synthVoice(f0Hz = 238.0, formantBoostHz = 1650.0)

        val pauloPrint = SpeakerRecognitionEngine.extractVoiceprint(pauloEnroll)
        val ritaPrint = SpeakerRecognitionEngine.extractVoiceprint(ritaEnroll)
        assertNotNull(pauloPrint)
        assertNotNull(ritaPrint)
        assertTrue(pauloPrint!!.quality.isSufficientForEnrollment)
        assertTrue(ritaPrint!!.quality.isSufficientForEnrollment)

        val serialized = SpeakerRecognitionEngine.serializeEmbedding(pauloPrint.embedding)
        val deserialized = SpeakerRecognitionEngine.deserializeEmbedding(serialized)
        assertNotNull(deserialized)

        val merged = SpeakerRecognitionEngine.mergeEmbeddings(deserialized!!, 1, pauloPrint.embedding)
        val candidates = listOf(
            EnrolledVoiceCandidate(1L, "Paulo", isOwner = true, isAllowed = true, embedding = merged),
            EnrolledVoiceCandidate(2L, "Rita", isOwner = false, isAllowed = false, embedding = ritaPrint.embedding)
        )

        val pauloProbe = synthVoice(f0Hz = 118.0, formantBoostHz = 535.0, durationMs = 1200)
        val pauloMatch = SpeakerRecognitionEngine.identifySpeaker(pauloProbe, candidates)
        assertTrue(pauloMatch is SpeakerMatchResult.Matched)
        assertEquals("Paulo", (pauloMatch as SpeakerMatchResult.Matched).candidate.profileName)
        assertTrue(pauloMatch.candidate.isOwner)

        val ritaProbe = synthVoice(f0Hz = 234.0, formantBoostHz = 1620.0, durationMs = 1200)
        val ritaMatch = SpeakerRecognitionEngine.identifySpeaker(ritaProbe, candidates)
        assertTrue(ritaMatch is SpeakerMatchResult.Matched)
        assertEquals("Rita", (ritaMatch as SpeakerMatchResult.Matched).candidate.profileName)
        assertFalse(ritaMatch.candidate.isAllowed)

        val silentSamples = ShortArray(SpeakerRecognitionEngine.SAMPLE_RATE) { 5 }
        val quietResult = SpeakerRecognitionEngine.identifySpeaker(silentSamples, candidates)
        assertTrue(quietResult is SpeakerMatchResult.AudioTooQuiet)
    }

    @Test
    fun detectsProjectStacksAuditsRisksAndBuildsProvisionTemplates() {
        val androidStack = ProjectWorkspaceEngine.detectStack(
            paths = listOf("app/build.gradle.kts", "app/src/main/java/com/example/MainActivity.kt"),
            sampleTextMap = mapOf("app/build.gradle.kts" to "android { compose = true }")
        )
        assertTrue(androidStack.contains("Android"))

        val nodeStack = ProjectWorkspaceEngine.detectStack(
            paths = listOf("package.json", "src/index.ts", "Dockerfile"),
            sampleTextMap = mapOf("package.json" to """{"dependencies":{"react":"^19.0.0","vite":"^6.0.0"}}""")
        )
        assertTrue(nodeStack.contains("React + Vite"))

        val riskyFiles = listOf(
            ProjectSourceFile(
                relativePath = "src/config.ts",
                content = """
                    const apiKey = "sk-live-secret-1234567890abcdef";
                    const endpoint = "http://api.meuservico.com/v1/users";
                    const query = "SELECT * FROM users WHERE id = " + userId;
                    // TODO: corrigir validacao
                """.trimIndent(),
                sizeBytes = 250L,
                lineCount = 4
            )
        )
        val findings = ProjectWorkspaceEngine.auditProjectFiles(riskyFiles)
        assertTrue(findings.any { it.severity == AuditSeverity.CRITICAL && it.title.contains("OpenAI") || it.title.contains("API") })
        assertTrue(findings.any { it.severity == AuditSeverity.WARNING && it.title.contains("HTTP") })
        assertTrue(findings.any { it.severity == AuditSeverity.CRITICAL && it.title.contains("SQL") })
        assertTrue(findings.any { it.title.contains(".gitignore") })

        val dockerFiles = ProjectWorkspaceEngine.buildTemplateFiles(
            kind = ProvisionTemplateKind.DOCKER_STACK,
            projectName = "MinhaApi",
            detectedStack = "Python FastAPI"
        )
        assertEquals(3, dockerFiles.size)
        assertTrue(dockerFiles.any { it.relativePath == "Dockerfile" && it.content.contains("uvicorn") })
        assertTrue(dockerFiles.any { it.relativePath == "docker-compose.yml" })

        val fastApiFiles = ProjectWorkspaceEngine.buildTemplateFiles(
            kind = ProvisionTemplateKind.STARTER_PYTHON_FASTAPI,
            projectName = "ApiEliza",
            detectedStack = "Python FastAPI"
        )
        assertTrue(fastApiFiles.any { it.relativePath == "app/main.py" && it.content.contains("FastAPI") })

        assertEquals("google/gson", ProjectWorkspaceEngine.normalizeGithubRepoSlug("https://github.com/google/gson.git"))
        assertEquals("openai/openai-node", ProjectWorkspaceEngine.normalizeGithubRepoSlug("openai/openai-node"))
        assertNull(ProjectWorkspaceEngine.normalizeGithubRepoSlug("invalido"))
    }
}
