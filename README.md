# Zap Transcritor

Transcreve o áudio mais recente recebido no WhatsApp Business (Whisper large-v3 / Groq),
mostra a transcrição em uma notificação pop-up e guarda as últimas 10 no histórico.

## Gerar o APK
1. Suba estes arquivos na branch `main` do seu repositório no GitHub.
2. Aba **Actions → Build APK** (roda a cada push, ou *Run workflow*).
3. Baixe o artefato **zap-transcritor-apk** (`app-debug.apk`).

## Uso
1. Informe a API Key da Groq.
2. **Testar transcrição**: transcreve o áudio mais recente da pasta e mostra o pop-up.
   No primeiro uso o Android pede a pasta; o seletor já abre na pasta padrão
   (`Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes`).
   Toque em "Usar esta pasta". Para outra pasta, use **Escolher outra pasta**.
3. **Iniciar**: a cada 10 s procura um áudio mais recente que o último tratado (referência
   pelo nome PTT-AAAAMMDD-WA00NN). Se achar, transcreve só o mais recente.
4. Volta sozinho após reiniciar o telefone. Desative a otimização de bateria do app.

Subpastas "Sent" (enviados) são ignoradas. A varredura olha só as 3 subpastas mais recentes
de cada nível (`RECENT_DIRS` em `Engine.kt`).

## Se o app parar de ficar ativo (Motorola / Android 15)
1. No app, toque em "Remover otimização de bateria" e permita.
2. Configurações > Apps > Zap Transcritor > Bateria: escolha "Sem restrições".
3. Desative "Bateria adaptável". Na tela de Recentes, use o cadeado do app para travá-lo, e não deslize para fechar.
4. No fim da tela do app, "Últimos encerramentos" mostra o motivo registrado pelo Android.
Um vigia confere a cada ~15 min se o serviço está rodando e o reinicia se foi encerrado.
