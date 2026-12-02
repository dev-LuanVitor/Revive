REVIVE

Dando uma nova vida aos smartphones.

O REVIVE é um projeto Android criado com uma proposta: combater a obsolescência de dispositivos e ajudar smartphones a continuarem úteis por mais tempo.

A ideia é oferecer ferramentas de diagnóstico, gerenciamento e otimização, dando ao usuário mais controle sobre o próprio aparelho.

«Tecnologia não deveria ter prazo de validade.»

Sobre o projeto

O REVIVE reúne ferramentas para analisar o funcionamento do dispositivo, identificar possíveis desperdícios de recursos e permitir ajustes controlados pelo usuário.

Suas principais diretrizes são:

- Controle: o usuário decide quais alterações serão aplicadas.
- Transparência: cada recomendação deve explicar o motivo.
- Reversibilidade: alterações compatíveis podem ser desfeitas.
- Segurança: ações sensíveis exigem confirmação.

Funcionalidades

Diagnóstico e gerenciamento

- Perfis de segurança para classificar aplicativos.
- Identificação de aplicativos que podem ser desnecessários.
- Histórico de alterações com possibilidade de restauração.
- Verificação do estado atual antes de restaurar configurações.

Gerenciamento de arquivos

- Análise de arquivos grandes e pastas.
- Identificação de resíduos.
- Visualização do espaço ocupado por aplicativos e cache.
- Lixeira interna com possibilidade de restauração por até 7 dias.

Gerenciamento em segundo plano

- Identificação de aplicativos iniciados com o sistema.
- Visualização de serviços ativos.
- Opções para restringir atividades em segundo plano.
- Registro das alterações no histórico.

Guardião

Monitoramento de indicadores do dispositivo:

- Memória RAM.
- Carga do processador.
- Velocidade do disco.
- Temperatura.
- Armazenamento.

O Guardião apresenta possíveis problemas, explica suas recomendações e permite aplicar correções mediante confirmação.

Requisitos e compatibilidade

- Plataforma: Android.
- Algumas operações avançadas dependem do Shizuku.
- Android 11 ou superior: determinadas operações podem exigir depuração sem fio.
- Android 7 a 10: algumas operações avançadas exigem ADB por computador ou acesso root.

A disponibilidade das funções depende da versão do Android, do fabricante e das permissões concedidas.

Compilação

Android Studio

1. Abra a pasta "Revive" no Android Studio.
2. Aguarde a sincronização do Gradle.
3. Acesse Build > Build App Bundle(s) / APK(s) > Build APK(s).
4. Encontre o APK em "app/build/outputs/apk/".

GitHub Actions

1. Envie o código para um repositório GitHub.
2. Acesse a aba Actions.
3. Execute o workflow de compilação.
4. Baixe o APK gerado nos artefatos da execução.

Limitações conhecidas

- O monitoramento do Guardião funciona enquanto sua tela está aberta.
- O acesso a todos os arquivos depende de permissões específicas do Android.
- Algumas operações de gerenciamento exigem Shizuku.
- A distribuição pela Play Store pode exigir justificativas para permissões restritas.

Licença

Este projeto está licenciado sob a GNU General Public License v3.0 (GPL-3.0).

Você pode utilizar, modificar e distribuir o código, respeitando as condições da licença.

Consulte o arquivo ""LICENSE"" (LICENSE) para conhecer os termos completos.

Filosofia

O REVIVE nasceu de uma ideia simples: um smartphone não deveria se tornar descartável apenas porque ficou mais antigo.

Queremos explorar maneiras de devolver controle, utilidade e autonomia aos dispositivos, prolongando sua vida útil por meio de software.

REVIVE. Seu dispositivo merece continuar vivo.
