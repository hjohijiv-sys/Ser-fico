# Seráfico

Visualizador simples de arquivos `.log` para Android.

## Como funciona

- Toque em **+** e informe um nome para identificar a origem do log (por exemplo, o nome do script que escreve nele).
- Anexe um arquivo `.log` existente pelo seletor de documentos do Android.
- O arquivo aparece em um card, com seu conteúdo exibido no painel abaixo e atualizado automaticamente a cada 2 segundos.
- Use **Remover** para retirar a configuração da lista.

O app não cria, executa, interrompe ou modifica scripts. Apenas lê os arquivos selecionados, usando o Storage Access Framework e a permissão persistente de leitura concedida pelo Android.

## Desenvolvimento

Projeto Android nativo em Java, com layouts XML. A identidade visual e os componentes de card foram preservados.
