const btn = document.querySelector('.talk');
const content = document.querySelector('.content');

// Função para salvar interações localmente no Chromebook
function salvarInteracaoLocal(comandoUsuario, respostaIA) {
    if (typeof chrome !== "undefined" && chrome.storage) {
        chrome.storage.local.get({ historico: [] }, function(resultado) {
            const novoHistorico = resultado.historico;
            novoHistorico.push({ 
                usuario: comandoUsuario, 
                ia: respostaIA, 
                data: new Date().toLocaleString() 
            });
            
            chrome.storage.local.set({ historico: novoHistorico }, function() {
                console.log("Interação salva com sucesso no armazenamento local.");
            });
        });
    } else {
        console.log("Chrome storage não está disponível no momento.");
    }
}

function speak(text) {
    const text_speak = new SpeechSynthesisUtterance(text);

    text_speak.rate = 1;
    text_speak.volume = 1;
    text_speak.pitch = 1;

    window.speechSynthesis.speak(text_speak);
}

// Alterado para falar a frase exata solicitada assim que iniciar
window.addEventListener('load', () => {
    speak("eu sou Eliza, em que posso ajuda-lo hoje?");
});

const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
const recognition = new SpeechRecognition();

recognition.onresult = (event) => {
    const currentIndex = event.resultIndex;
    const transcript = event.results[currentIndex][0].transcript;
    content.textContent = transcript;
    takeCommand(transcript.toLowerCase());
};

btn.addEventListener('click', () => {
    content.textContent = "Eliza está ouvindo...";
    recognition.start();
});

function takeCommand(message) {
    let finalText = ""; // Variável para armazenar a resposta da Eliza

    if (message.includes('oi') || message.includes('olá')) {
        finalText = "Olá, em que posso ajudá-lo";
        speak(finalText);
    } else if (message.includes("abra o google")) {
        window.open("https://google.com", "_blank");
        finalText = "Iniciando Google...";
        speak(finalText);
    } else if (message.includes("abrir youtube")) {
        window.open("https://youtube.com", "_blank");
        finalText = "Iniciando Youtube...";
        speak(finalText);
    } else if (message.includes("abrir facebook")) {
        window.open("https://facebook.com", "_blank");
        finalText = "Iniciando Facebook...";
        speak(finalText);
    } else if (message.includes('quais') || message.includes('o que') || message.includes('quais são')) {
        window.open(`https://www.google.com/search?q=${message.replace(/ /g, "+")}`, "_blank");
        finalText = "Ok Senhor, sua informação está sendo pesquisada no google: " + message;
        speak(finalText);
    } else if (message.includes('wikipedia')) {
        window.open(`https://br.wikipedia.org/wiki/${message.replace("wikipedia", "").trim()}`, "_blank");
        finalText = "OK Senhor, sua informação está sendo pesquisada na wikipedia: " + message;
        speak(finalText);
    } else if (message.includes('hora')) {
        const time = new Date().toLocaleString(undefined, { hour: "numeric", minute: "numeric" });
        finalText = "hora atual " + time;
        speak(finalText);
    } else if (message.includes('data')) {
        const date = new Date().toLocaleString(undefined, { month: "short", day: "numeric" });
        finalText = "data de hoje " + date;
        speak(finalText);
    } else if (message.includes('calculadora')) {
        window.open('calculator:///');
        finalText = "abrir calculadora";
        speak(finalText);
    } else {
        window.open(`https://www.google.com/search?q=${message.replace(/ /g, "+")}`, "_blank");
        finalText = "Ok, pesquisando no Google: " + message;
        speak(finalText);
    }

    // Salva a interação na memória local do Chromebook
    if (finalText !== "") {
        salvarInteracaoLocal(message, finalText);
    }
}

// Tratamento de erros de reconhecimento de voz
recognition.onerror = (event) => {
    console.error('Erro no reconhecimento de voz:', event.error);
    content.textContent = "Erro ao ouvir. Tente novamente.";
    speak("Desculpe, não consegui ouvir. Pode tentar novamente?");
};

recognition.onend = () => {
    console.log('Reconhecimento de voz encerrado');
};