# Otimizador Lite v0.3 (Android)

App leve (só a biblioteca do Shizuku) que diagnostica armazenamento, RAM, animações e apps pouco usados,
e leva você direto às telas de Ajustes certas.

## Como gerar o APK

### Opção A: Android Studio (mais simples)
1. Instale o Android Studio e use **File > Open** na pasta `OtimizadorLite`.
2. Espere o *Gradle Sync* terminar.
3. **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
4. O APK fica em `app/build/outputs/apk/`. Use o de `release` (menor e otimizado) ou o de `debug`.

### Opção B: sem instalar nada (GitHub Actions)
1. Crie um repositório no GitHub e envie o conteúdo desta pasta.
2. Abra a aba **Actions > Build APK** (roda sozinho a cada push).
3. Ao terminar, baixe o artefato **otimizador-lite-apk**.

## Instalar no celular
Copie o `.apk`, abra e permita "instalar apps desconhecidos" quando o Android pedir.

## Observações
- O APK `release` desta versão é assinado com a chave de debug, só para testes. Para a Play Store será preciso uma chave própria.
- A permissão `QUERY_ALL_PACKAGES` é restrita na Play Store e exigirá justificativa.
- minSdk 24 (Android 7.0).

## Modo avançado (Shizuku), novo na v0.2
Precisa do app **Shizuku** instalado e ativo:
- Android 11+: inicie pelo próprio Shizuku, com depuração sem fio.
- Android 7 a 10: exige um computador com adb a cada reinicialização, ou root.

Ações: animações 0,5x/1x, limpar cache de todos os apps (`pm trim-caches`), manutenção do armazenamento
(`sm idle-maint run`), compilação otimizada dos apps (`cmd package compile`), diagnóstico de CPU/RAM
(`dumpsys`) e restrição reversível de apps parados em segundo plano (`cmd appops`, Android 8+).

## Histórico
- v0.2: modo avançado com Shizuku; corrigido erro de compilação da v0.1 (`availableBytes`).
- v0.3: novo visual (índice de fluidez, cartões, tema claro/escuro, ações em blocos, ícones dos apps).
