# Musicas

Sistema pessoal de músicas, de código aberto, em duas partes:

- **Servidor** (`servidor/`): o **ytopus** acompanha uma playlist do YouTube, baixa o áudio em Opus e organiza
  em pastas por canal; o **Syncthing** leva essas pastas para o celular (e traz de volta as correções feitas nele).
- **App Android** (`android/`): toca e organiza as músicas **offline**, direto da memória do celular.

```
SERVIDOR (Docker)                                    CELULAR (Android)
ytopus ──► musicas/<Canal>/<Título> [ID].opus  ◄══ Syncthing ══►  Music/Musicas/…  ──►  app Musicas
            (baixa da playlist, avisa no Telegram)   (mão dupla)                         (toca, organiza)
```

O app não fala com o servidor: só lê arquivos. Funciona em modo avião.

## App Android

Kotlin + Jetpack Compose + Material 3, Media3 (ExoPlayer + MediaSession), Palette.

**Pronto (versão 0.2):**
- Você escolhe as pastas onde estão as músicas (várias; subpastas entram, e cada uma vira um "canal").
- Formatos: opus, mp3, m4a, aac, ogg, flac, wav, mka, webm. Vídeos (mp4, mkv, mov…) tocam só o som.
- Início, Buscar (sem diferenciar acento/maiúscula), Biblioteca (canais e músicas), lista de cada canal.
- Tocando agora com a cor da capa, fila, aleatório (sem interromper a música atual), repetir.
- Segundo plano, notificação, tela de bloqueio e fone Bluetooth.
- Títulos limpos: esconde "(Official Music Video)", "[Lyrics]" etc. e separa "Artista - Título".
- Tema azul-escuro ou preto AMOLED.

**Planejado:**
- Tags (a mesma música em várias listas) e playlists por regra, que se atualizam sozinhas.
- Estatísticas: mais tocadas, nunca tocadas, mais puladas, esquecidas, por hora do dia.
- Letras sincronizadas (`.lrc`, LRCLIB, ou colar e sincronizar tocando), com tradução.
- Pular trechos sem música dos clipes (SponsorBlock), timer para dormir, repetir trecho A-B.
- Backup de tags e estatísticas em `biblioteca.json`, levado ao servidor pelo Syncthing.

**Identidade de uma música:** o ID do YouTube no nome do arquivo (`Título [dQw4w9WgXcQ].opus`).
Arquivos sem ID usam um resumo de nome + tamanho. Nunca o caminho: mover de pasta não perde nada.

### Compilar

Requer JDK 17 e Android SDK (API 35).

```bash
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew testDebugUnitTest assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

O build `release` está assinado com a chave de debug, só para instalar no próprio aparelho.

## Servidor

### ytopus

Veja [servidor/ytopus/README.md](servidor/ytopus/README.md). Configuração no `.env`, a partir do `.env.example`.

### Syncthing

`servidor/syncthing/compose.yml` espera estar ao lado do ytopus (`~/syncthing` e `~/ytopus`).

```bash
cd ~/syncthing && docker compose up -d
```

- A interface web escuta só em `127.0.0.1:8384`. Para acessar, crie um túnel SSH:
  `ssh -N -L 8384:127.0.0.1:8384 usuario@servidor` e abra http://localhost:8384.
- Pasta de músicas em **Enviar e receber** nos dois lados. O que o celular apagar ou substituir fica 30 dias
  em `versoes/` (lixeira do Syncthing, tipo `trashcan`, fora da pasta de músicas).
- No celular use o **Syncthing-Fork**. Se a rede bloquear a descoberta automática, informe o endereço do
  servidor no dispositivo: `tcp://IP-do-servidor:22000`.
- Ignore o lixo do Android nos dois lados (`.stignore`):
  ```
  (?d).trashed-*
  (?d).pending-*
  (?d).thumbnails
  (?d).nomedia
  ```

## Licença

[GPLv3](LICENSE).
