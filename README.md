# Revive v0.5 (Android)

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

## O que há de novo na v0.5
- **Arquivos** (tela `FilesActivity`): limpeza profunda com pré-visualização, resíduos identificáveis, arquivos grandes, análise de pastas, espaço por app e cache. Apagar manda para uma lixeira do Revive (7 dias) que permite restaurar.
- **Segundo plano** (tela `BackgroundActivity`): apps que iniciam ao ligar e apps com serviços ativos, marcando os desnecessários. Dá para restringir o segundo plano ou bloquear o início automático, tudo reversível e registrado no Histórico. Apps essenciais nunca aparecem.
- **Guardião** (tela `GuardianActivity`): monitora RAM, carga do processador, velocidade do disco, temperatura e armazenamento em tempo real, explica cada achado ("por que acho isso"), propõe correções que só são aplicadas com confirmação, mede o efeito e aprende o que ajuda no seu aparelho.

## Observações
- O histórico usa `SQLiteOpenHelper` direto (sem Room) para manter o app leve.
- O `applicationId` continua `com.otimizador.lite` para a v0.4 instalar por cima da anterior. Troque antes de publicar.
- O APK `release` é assinado com a chave de debug, só para testes.
- `QUERY_ALL_PACKAGES` é restrita na Play Store e exigirá justificativa.
- Modo avançado: precisa do app Shizuku (Android 11+ por depuração sem fio; Android 7 a 10 exige computador com adb ou root).
- v0.5: telas Arquivos, Segundo plano e Guardião registradas no manifesto, com as permissões de arquivos.

## Limites conhecidos
- O monitoramento do Guardião roda só enquanto a tela está aberta (poupa bateria). Um serviço em segundo plano fica para uma próxima versão.
- A tela Arquivos usa "acesso a todos os arquivos" (Android 11+) ou a permissão de armazenamento (Android 7 a 10). A Play Store exige justificativa para esse acesso.
- Restringir apps, bloquear início automático e ver serviços ativos exigem o Shizuku.
