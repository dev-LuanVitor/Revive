# Revive v0.4 (Android)

Diagnóstico e ajustes para celulares ficarem mais ágeis, com reversão de tudo que é alterado.

## Como gerar o APK

### Opção A: Android Studio
1. **File > Open** na pasta `Revive`, espere o *Gradle Sync*.
2. **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
3. O APK fica em `app/build/outputs/apk/` (o de `release` é menor e otimizado).

### Opção B: sem instalar nada (GitHub Actions)
1. Crie um repositório no GitHub e envie o conteúdo desta pasta.
2. Aba **Actions > Build APK** (roda a cada push) e baixe o artefato.

## O que há de novo na v0.4
- **Nome e identidade:** Revive, logo nova, paleta #8BE4A5 / #111713 / #242C27 / #E8C779, formas de "folha" e títulos em serifa.
- **Perfis inteligentes de apps:** seguro (recomendado), avançado (atenção, pede confirmação), protegido (só diagnóstico) e incerto (nenhuma ação). A classificação usa a função do app (launcher, teclado, telefone, SMS, acessibilidade, administrador do dispositivo), permissões, push, categoria e uso recente.
- **Histórico e reversão:** toda alteração é registrada em SQLite (pacote, ação, estado anterior, estado aplicado, data, resultado, se é reversível). Antes de restaurar, o app confere o estado atual e não sobrescreve algo que você mudou depois. Cada ação indica se é reversível.

## Observações
- O histórico usa `SQLiteOpenHelper` direto (sem Room) para manter o app leve.
- O `applicationId` continua `com.otimizador.lite` para a v0.4 instalar por cima da anterior. Troque antes de publicar.
- O APK `release` é assinado com a chave de debug, só para testes.
- `QUERY_ALL_PACKAGES` é restrita na Play Store e exigirá justificativa.
- Modo avançado: precisa do app Shizuku (Android 11+ por depuração sem fio; Android 7 a 10 exige computador com adb ou root).
