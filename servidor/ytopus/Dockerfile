FROM debian:stable-slim

# Versão do deno fixada para builds reprodutíveis. Confirme a versão estável atual
# em https://github.com/denoland/deno/releases antes de implementar.
ARG DENO_VERSION=v2.9.9

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      ffmpeg curl unzip ca-certificates python3 python3-venv \
 && rm -rf /var/lib/apt/lists/*

# deno: runtime de JavaScript exigido pelo yt-dlp para o YouTube
RUN curl -fsSL "https://github.com/denoland/deno/releases/download/${DENO_VERSION}/deno-x86_64-unknown-linux-gnu.zip" -o /tmp/deno.zip \
 && unzip /tmp/deno.zip -d /usr/local/bin \
 && chmod +x /usr/local/bin/deno \
 && rm /tmp/deno.zip

# yt-dlp num venv (o Debian bloqueia pip global), com o extra [default]
RUN python3 -m venv /opt/ytdlp \
 && /opt/ytdlp/bin/pip install --no-cache-dir "yt-dlp[default]"
ENV PATH="/opt/ytdlp/bin:$PATH"
# O UID 1000 nao tem pasta pessoal na imagem: cache do yt-dlp e do deno em /tmp
ENV HOME=/tmp XDG_CACHE_HOME=/tmp/.cache

COPY scripts/ytopus.py scripts/pagina.html /usr/local/lib/

ENTRYPOINT ["/opt/ytdlp/bin/python", "-u", "/usr/local/lib/ytopus.py"]
