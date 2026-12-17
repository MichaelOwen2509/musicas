# ytopus: playlist do YouTube em áudio Opus

A cada `INTERVAL` segundos, verifica uma playlist pública, baixa só o áudio de todos os vídeos que ainda não tem em Opus e avisa no Telegram. A mensagem mostra uma barra de progresso, e o comando `/status` mostra o estado do servidor, e `/buscar nome` procura uma música e manda o arquivo, e `/musicas` mostra a lista completa.

## Aviso: termos de uso e licença

Os Termos de Serviço do YouTube proíbem, em regra, baixar conteúdo fora dos recursos oficiais. Por isso, o padrão é `LICENSE_FILTER=cc-only`, que só baixa vídeos com licença Creative Commons, que permite reuso.

`LICENSE_FILTER=off` **desliga essa proteção** e baixa vídeos de qualquer licença. É uma decisão consciente do dono da instalação, responsável por respeitar os termos e os direitos autorais.

Não use cookies de conta: além de desnecessários, aumentam o risco de a conta ser sinalizada.

## Instalação

```bash
cp .env.example .env
chmod 600 .env
mkdir -p data musicas
sudo chown -R 1000:1000 data musicas
docker compose up -d --build
```

Preencha o `.env` antes do último comando. O container religa junto com o servidor, a não ser que tenha sido parado à mão.

## Variáveis

| Variável | Obrigatória | Padrão | Descrição |
|---|---|---|---|
| `PLAYLIST_URL` | sim | - | URL da playlist pública |
| `TELEGRAM_TOKEN` | sim | - | Token do bot (BotFather) |
| `TELEGRAM_CHAT_ID` | sim | - | Chat que recebe as mensagens |
| `INTERVAL` | não | `900` | Segundos entre checagens |
| `LICENSE_FILTER` | não | `cc-only` | `cc-only` ou `off` (ver aviso) |

## Manutenção

- Logs: `docker compose logs --tail 200`
- Atualizar, inclusive após alerta de 403: `docker compose build --pull --no-cache && docker compose up -d`
- Parar: `docker compose down`. O `data/archive.txt` lista o que já foi baixado: sem ele, o programa confere tudo de novo e baixa o que tiver sido apagado da pasta.
