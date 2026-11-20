# Seráfico

Orquestrador de scripts para Termux. Crie scripts pelo app, eles são gravados
e executados dentro do Termux, e os logs aparecem direto no card de cada script.

## Como funciona

- **Criar script**: toque em **+**, dê um nome, escreva o conteúdo (shell) e
  informe onde o `.log` deve ser salvo. Ao salvar, o app envia o script para
  `~/serafico-scripts/<nome>.sh` dentro do Termux via `RUN_COMMAND`.
- **Run / Stop**: o botão no card dispara a execução redirecionando toda a
  saída (`stdout`+`stderr`) para o `.log` informado. O mesmo card lê esse
  arquivo a cada 1,5s e mostra as últimas linhas logo abaixo do nome do script.
- **Por que o log precisa ficar em `/sdcard/...`**: o diretório pessoal do
  Termux (`/data/data/com.termux/files/home`) é privado ao próprio Termux;
  nenhum outro app, incluindo este, consegue ler arquivos de lá sem root.
  Por isso o campo de log sugere `/sdcard/Serafico/logs/<nome>.log` — um
  caminho em armazenamento compartilhado, que o Termux também enxerga em
  `~/storage/shared/Serafico/logs/...` após rodar `termux-setup-storage`.

## Pré-requisitos no Termux

1. Instalar o Termux (F-Droid/GitHub — a versão da Play Store tem o
   RUN_COMMAND desabilitado).
2. Em `~/.termux/termux.properties`, descomentar/adicionar:
   ```
   allow-external-apps=true
   ```
   e rodar `termux-reload-settings`.
3. Rodar `termux-setup-storage` uma vez, para liberar `/sdcard` ao Termux.
4. Dar ao Seráfico a permissão **"Executar comandos no Termux"** quando
   solicitada (ou em Ajustes > Apps > Seráfico > Permissões).

## Estrutura

- `MainActivity` — lista de scripts (RecyclerView) + FAB para criar.
- `AddScriptActivity` — formulário de criação (nome, conteúdo, caminho do log).
- `TermuxCommandHelper` — monta e envia os `Intent`s `com.termux.RUN_COMMAND`
  (gravar script, rodar, matar processo).
- `LogTailer` — lê as últimas linhas de um `.log` sem carregar o arquivo inteiro.
- `ScriptAdapter` — cards com polling do log enquanto o script está rodando.
- `ScriptRepository` — persistência local simples (SharedPreferences).

## Limitações conhecidas deste scaffold

- "Stop" usa `pkill -f <caminho-do-script>`; não cobre processos daemonizados
  que se desvinculam do próprio nome do script.
- Sem tratamento de concorrência se dois scripts tiverem o mesmo nome — o
  slug vira o nome do arquivo, então nomes diferentes devem gerar slugs
  diferentes.
- `MANAGE_EXTERNAL_STORAGE` exige liberação manual nas configurações do
  Android em versões recentes (ou substituir por SAF/`ACTION_OPEN_DOCUMENT_TREE`
  para uma solução mais "scoped-storage friendly").
