"""ytopus: baixa uma playlist do YouTube em Opus e conversa pelo Telegram.

Duas threads: a principal verifica a playlist e baixa; a outra atende os comandos.
"""
import difflib, glob, html, json, os, re, shutil, subprocess, threading, time, unicodedata
import http.client, socket, urllib.parse
import urllib.error, urllib.request, uuid, zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import yt_dlp
from yt_dlp.utils import match_filter_func, sanitize_filename

PLAYLIST = os.environ["PLAYLIST_URL"]
TOKEN = os.environ["TELEGRAM_TOKEN"]
CHAT = os.environ["TELEGRAM_CHAT_ID"]
INTERVALO = int(os.environ.get("INTERVAL", "900"))
LICENCA = os.environ.get("LICENSE_FILTER", "cc-only")
API = os.environ.get("TELEGRAM_API", "https://api.telegram.org")  # trocado nos testes

MUSICAS, DADOS = "/music", "/data"
ARCHIVE = f"{DADOS}/archive.txt"
FALHAS, ALERTAS = f"{DADOS}/falhas.json", f"{DADOS}/alertas.json"
BALOES = f"{DADOS}/baloes.json"  # id do vídeo -> {"mid": mensagem, "ok": já entregue}
PAGINA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "pagina.html")
PAINEL, VIVO = f"{DADOS}/painel.json", f"{DADOS}/vivo.json"
LIMITE_TELEGRAM = 49_000_000  # bots enviam até 50 MB
ESPACO_MINIMO = 500 * 1024**2
INICIO = time.time()
ANTES = INICIO  # último sinal de vida antes deste início

# Estado compartilhado com o /status
E = {"playlist": "?", "ids": [], "videos": {}, "atual": None, "fila": None, "ultima": None,
     "proxima": None, "checada": None, "espera": 0,
     "envio": None, "falha_envio": None, "progresso": time.time(), "tg_ok": time.time(), "queda": None, "ultimo_mid": 0, "erro": None}
TRAVA = threading.Lock()
silencio_ate = 0.0  # pausa pedida pelo Telegram (rate limit) ou por falha de rede


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------- Formatação ----------
def esc(s):
    return html.escape(str(s or "?"), quote=False)


def tam(b):
    for u in ("B", "KB", "MB", "GB"):
        if b < 1024 or u == "GB":
            return f"{b:.0f} {u}" if u in ("B", "KB") else f"{b:.1f} {u}".replace(".", ",")
        b /= 1024


def tempo(s):
    s = int(max(s, 0))
    d, h, m = s // 86400, s % 86400 // 3600, s % 3600 // 60
    if d:
        return f"{d}d {h}h"
    if h:
        return f"{h}h {m}min"
    return f"{m}min" if m else f"{s}s"


def barra(f, n=10):
    k = round(min(max(f, 0), 1) * n)
    p = min(max(f, 0), 1) * 100
    num = f"{p:.1f}".replace(".", ",") if 0 < p < 10 else f"{p:.0f}"
    return f"{'▰' * k}{'▱' * (n - k)} {num}%"


# ---------- Telegram ----------
def api(metodo, espera=15, essencial=False, **dados):
    """Chama a API. Devolve None se falhar; nunca derruba o download."""
    global silencio_ate
    pausa = silencio_ate - time.time()
    if pausa > 0 and metodo != "getUpdates":
        if not essencial:
            return None
        time.sleep(min(pausa, 60))
    req = urllib.request.Request(f"{API}/bot{TOKEN}/{metodo}", json.dumps(dados).encode(),
                                 {"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=espera) as r:
            res = json.load(r)["result"]
        contato(res if metodo.startswith("send") else None)
        return res
    except urllib.error.HTTPError as e:
        contato()
        try:
            corpo = json.load(e)
        except Exception:
            corpo = {}
        desc = corpo.get("description", "")
        if "not modified" in desc:
            return {}
        if "no text in the message" in desc:
            return {"midia": True}  # o balão já virou a música
        if "message to edit not found" in desc:
            return {"sumiu": True}  # o dono apagou o balão
        silencio_ate = time.time() + corpo.get("parameters", {}).get("retry_after", 0)
        log(f"[telegram] {metodo}: {e.code} {desc}")
    except Exception as e:
        if metodo != "getUpdates":
            silencio_ate = time.time() + 5
        log(f"[telegram] {metodo}: {type(e).__name__}")
    return None


def contato(res=None):
    """Registra que o Telegram respondeu; se fazia tempo, houve uma queda de internet."""
    agora = time.time()
    if agora - E["tg_ok"] > 180:
        E["queda"] = (E["tg_ok"], agora)
    E["tg_ok"] = agora
    if isinstance(res, dict):
        E["ultimo_mid"] = max(E["ultimo_mid"], res.get("message_id", 0))


def enviar(texto, mudo=False, essencial=True):
    r = api("sendMessage", essencial=essencial, chat_id=CHAT, text=texto, parse_mode="HTML",
            disable_notification=mudo, link_preview_options={"is_disabled": True})
    return r.get("message_id") if r else None


def editar(mid, texto, essencial=False):
    """Devolve o estado do balão ({} = editado), ou None se o Telegram não respondeu."""
    res = api("editMessageText", essencial=essencial, chat_id=CHAT, message_id=mid, text=texto,
              parse_mode="HTML", link_preview_options={"is_disabled": True})
    return res if res is None or isinstance(res, dict) else {}


# Barras de progresso são pintadas por uma thread própria: se a rede engasga,
# o download e o envio não param para esperar o desenho da barra.
TELA, pincel = threading.Lock(), threading.Condition()
a_pintar = {}  # mensagem -> texto mais novo


def pintar(mid, texto):
    with pincel:
        a_pintar[mid] = texto
        pincel.notify()


def pintor():
    while True:
        with pincel:
            while not a_pintar:
                pincel.wait()
            mid = next(iter(a_pintar))
            texto = a_pintar.pop(mid)
        with TELA:
            editar(mid, texto)


def editar_final(mid, texto):
    """Edita agora, sem deixar uma barra atrasada passar por cima."""
    with pincel:
        a_pintar.pop(mid, None)
    with TELA:
        return editar(mid, texto, True)


def balao(vid, **novo):
    """Lê ou atualiza o balão de uma música. Sobrevive a reinícios."""
    with TRAVA:  # as duas threads mexem neste arquivo
        todos = ler(BALOES)
        b = todos.get(vid, {})
        if novo:
            todos[vid] = b = {**b, **novo}
            gravar(BALOES, todos)
        return b


def subir(metodo, campos, partes, avanco=None):
    """Envia arquivos (multipart) em pedaços. Devolve (resultado, erro)."""
    lim = uuid.uuid4().hex
    c = b"".join(f'--{lim}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode()
                 for k, v in campos.items())
    for k, (nome, dados) in partes.items():
        nome = re.sub(r'["\r\n\\]', "_", nome)
        c += (f'--{lim}\r\nContent-Disposition: form-data; name="{k}"; filename="{nome}"\r\n'
              "Content-Type: application/octet-stream\r\n\r\n").encode() + dados + b"\r\n"
    c += f"--{lim}--\r\n".encode()

    u = urllib.parse.urlsplit(API)
    Con = http.client.HTTPSConnection if u.scheme == "https" else http.client.HTTPConnection
    erro = ""
    for _ in range(3):
        con = Con(u.netloc, timeout=30)  # 30 s sem conseguir enviar um pedaço = travou
        try:
            con.connect()
            # sem isto o sistema guarda a música inteira na memória e a barra mente
            con.sock.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 131072)
            con.putrequest("POST", f"/bot{TOKEN}/{metodo}")
            con.putheader("Content-Type", f"multipart/form-data; boundary={lim}")
            con.putheader("Content-Length", str(len(c)))
            con.endheaders()
            for i in range(0, len(c), 32768):
                con.send(c[i:i + 32768])
                if avanco:
                    avanco(min(i + 32768, len(c)) / len(c))
            con.sock.settimeout(90)  # o Telegram ainda processa o arquivo
            resp = con.getresponse()
            corpo = json.loads(resp.read() or b"{}")
            contato(corpo.get("result") if metodo.startswith("send") else None)
            if resp.status == 200:
                return corpo["result"], ""
            erro = corpo.get("description", str(resp.status))
            espera = corpo.get("parameters", {}).get("retry_after")
            if not espera:
                break
            time.sleep(min(espera, 120) + 1)
        except Exception as e:
            erro = type(e).__name__
            log(f"[telegram] {metodo}: {erro}, tentando de novo")
            time.sleep(3)
        finally:
            con.close()
    log(f"[telegram] {metodo}: {erro}")
    E["falha_envio"] = erro
    return None, erro


def capa(vid):
    try:
        with urllib.request.urlopen(f"https://i.ytimg.com/vi/{vid}/mqdefault.jpg", timeout=15) as resp:
            return resp.read()
    except Exception:
        return None


alcancado = {}  # música -> maior fração já enviada


def entregar(vid, caminho, titulo, canal, mudo):
    """Transforma o balão da música no próprio arquivo. Devolve True se entregou."""
    texto, b = legenda(vid, titulo, canal, caminho), balao(vid)
    mid, tamanho = b.get("mid"), os.path.getsize(caminho)
    grande = tamanho > LIMITE_TELEGRAM
    cabeca = "📤 <b>Enviando para o chat</b>"
    if grande:
        texto += "\n📁 Grande demais para o Telegram: está só no servidor."
    inicio = texto if grande else andamento(cabeca, titulo, canal, 0.7)
    if mid:
        estado = editar_final(mid, inicio)
        if estado is None:
            return False  # sem Telegram agora
        if estado.get("midia"):  # um envio anterior chegou, só a resposta se perdeu
            balao(vid, ok=True)
            return True
        if estado.get("sumiu"):
            mid = None
    if not mid:
        mid = enviar(inicio, mudo)
        if not mid:
            return False
        balao(vid, mid=mid)
    if grande:
        balao(vid, ok=True)
        return True

    ult = t0 = time.time()

    def avanco(f):
        nonlocal ult
        E["envio"] = (titulo, f, t0)
        if f > alcancado.get(vid, 0):
            alcancado[vid], E["progresso"] = f, time.time()
        if time.time() - ult >= 4:
            ult = time.time()
            pintar(mid, andamento(cabeca, titulo, canal, 0.7 + 0.3 * f,
                                  f"{tam(tamanho * f)} de {tam(tamanho)}"))

    media = {"type": "document", "caption": texto, "parse_mode": "HTML"}
    if fid := b.get("file_id"):  # o Telegram já tem este arquivo
        res = api("editMessageMedia", espera=30, essencial=True, chat_id=CHAT, message_id=mid,
                  media={**media, "media": fid}, reply_markup=teclado())
        if res and not res.get("sumiu"):
            balao(vid, ok=True)
            return True
    nome = re.sub(r" \[[\w-]{11}\](?=\.opus$)", "", os.path.basename(caminho))
    with open(caminho, "rb") as f:
        partes = {"musica": (nome, f.read())}
    media["media"] = "attach://musica"
    if img := capa(vid):
        partes["capa"] = ("capa.jpg", img)
        media["thumbnail"] = "attach://capa"
    res, erro = subir("editMessageMedia", {"chat_id": CHAT, "message_id": mid, "media": json.dumps(media),
                                           "reply_markup": json.dumps(teclado())}, partes, avanco)
    if res or "not modified" in erro:
        fid = (res.get("document") or {}).get("file_id") if isinstance(res, dict) else None
        balao(vid, ok=True, **({"file_id": fid} if fid else {}))
        return True
    estado = editar_final(mid, andamento("📤 <b>Envio interrompido, vou tentar de novo</b>",
                                         titulo, canal, 0.7))
    if estado and estado.get("midia"):
        balao(vid, ok=True)
        return True
    return False


def andamento(cabeca, titulo, canal, f, detalhe=""):
    """Texto de uma música em andamento. A barra cobre todas as etapas e só some no fim."""
    L = [cabeca, f"🎵 {esc((titulo or '?')[:200])}"]
    if canal:
        L.append(f"👤 {esc(canal[:100])}")
    L += ["", barra(f)]
    if detalhe:
        L.append(detalhe)
    return "\n".join(L)


def som(caminho):
    """(duração em texto, 'Opus, 135 kbps · 3,3 MB')"""
    out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration,bit_rate", "-of",
                          "json", caminho], capture_output=True, text=True).stdout
    try:
        f = json.loads(out)["format"]
        seg, kbps = int(float(f["duration"])), int(f["bit_rate"]) // 1000
    except (ValueError, KeyError):
        return "?", f"Opus · {tam(os.path.getsize(caminho))}"
    h, m, x = seg // 3600, seg % 3600 // 60, seg % 60
    return (f"{h}:{m:02}:{x:02}" if h else f"{m}:{x:02}"), f"Opus, {kbps} kbps · {tam(os.path.getsize(caminho))}"


def legenda(vid, titulo, canal, caminho):
    dur, det = som(caminho)
    quem = f"👤 {esc(canal[:100])} · " if canal else ""
    return (f"✅ <b>{esc(titulo[:200])}</b>\n{quem}⏱ {dur}\n🎧 {det}\n"
            f"🔗 https://youtu.be/{vid}")


def dados_da_musica(caminho):
    """(id, título, canal) a partir do nome do arquivo e da playlist."""
    m = re.search(r"^(.*) \[([\w-]{11})\]\.opus$", os.path.basename(caminho))
    if not m:
        return None, os.path.basename(caminho), ""
    v = E["videos"].get(m[2], {})
    pasta = os.path.relpath(os.path.dirname(caminho), MUSICAS)
    return m[2], v.get("titulo") or m[1], v.get("canal") or ("" if pasta == "." else pasta)


# ---------- /buscar ----------
def palavras(t):
    """Minúsculas, sem acento e sem pontuação: 'Canção (Remix)' -> ['cancao', 'remix']"""
    t = unicodedata.normalize("NFKD", t)
    t = "".join(c for c in t if not unicodedata.combining(c))
    return re.findall(r"\w+", t.casefold())


def procurar(busca):
    """Devolve (exatos, parecidos): listas de (id, título, caminho). Caminho None = ainda na fila."""
    tudo, vistos = [], set()
    feitos = baixados()
    for cam in arquivos():
        vid, titulo, canal = dados_da_musica(cam)
        if vid and vid in feitos:
            vistos.add(vid)
            tudo.append((vid, titulo, cam, palavras(titulo + " " + canal)))
    for vid, v in list(E["videos"].items()):
        if vid in E["ids"] and vid not in vistos:
            tudo.append((vid, v["titulo"], None, palavras(v["titulo"] + " " + v["canal"])))
    tudo.sort(key=lambda x: (x[2] is None, x[1].casefold()))
    q = palavras(busca)
    if not q:
        return [], []
    exatos = [x[:3] for x in tudo if all(p in " ".join(x[3]) for p in q)]
    if exatos:
        return exatos, []
    # sem resultado: aceita erros de digitação
    notas = []
    for x in tudo:
        nota = sum(max((difflib.SequenceMatcher(None, p, w).ratio() for w in x[3]), default=0)
                   for p in q) / len(q)
        if nota >= 0.75:
            notas.append((nota, x[:3]))
    notas.sort(key=lambda n: -n[0])
    return [], [x for _, x in notas]


def mandar_musica(vid):
    """Manda uma música já baixada, com suas informações."""
    cam = next((c for c in arquivos() if dados_da_musica(c)[0] == vid), None)
    if not cam or vid not in baixados():
        titulo = E["videos"].get(vid, {}).get("titulo", "Essa música")
        enviar(f"⏳ <b>{esc(titulo)}</b>\nEstá na playlist, mas ainda não foi baixada.")
        return
    _, titulo, canal = dados_da_musica(cam)
    texto = legenda(vid, titulo, canal, cam) + (
        f"\n💾 No servidor há {tempo(time.time() - os.path.getmtime(cam))}")
    if os.path.getsize(cam) > LIMITE_TELEGRAM:
        enviar(texto + "\n📁 Grande demais para o Telegram: está só no servidor.")
        return
    # já enviada antes: o Telegram reaproveita o arquivo, sem novo upload
    if fid := balao(vid).get("file_id"):
        if api("sendDocument", espera=30, essencial=True, chat_id=CHAT, document=fid, caption=texto,
               parse_mode="HTML", reply_markup=teclado()):
            return
    with open(cam, "rb") as f:
        partes = {"document": (os.path.basename(cam)[:-len(f" [{vid}].opus")] + ".opus", f.read())}
    if img := capa(vid):
        partes["thumbnail"] = ("capa.jpg", img)
    aviso = enviar(f"📤 Enviando <b>{esc(titulo)}</b>...", mudo=True)
    res, _ = subir("sendDocument", {"chat_id": CHAT, "caption": texto, "parse_mode": "HTML",
                                  "reply_markup": json.dumps(teclado())}, partes)
    if res:
        if fid := (res.get("document") or {}).get("file_id"):
            balao(vid, file_id=fid)
        if aviso:
            api("deleteMessage", chat_id=CHAT, message_id=aviso)
    else:
        enviar("❌ Não consegui enviar agora. Tente de novo em alguns minutos.")


def buscar(texto):
    busca = texto.strip()[:100]
    if not busca:
        enviar("🔎 Escreva o nome depois do comando. Exemplo:\n<code>/buscar eternity</code>")
        return
    exatos, parecidos = procurar(busca)
    achados = exatos or parecidos
    if not achados:
        enviar(f"❌ Não achei <b>{esc(busca)}</b> no servidor nem na playlist.")
        return
    if len(exatos) == 1:
        mandar_musica(exatos[0][0])
        return
    n = len(achados)
    titulo = (f"🔎 Achei <b>{n}</b> para <b>{esc(busca)}</b>" if exatos
              else f"🤔 Não achei <b>{esc(busca)}</b>. Você quis dizer:")
    if n > 10:
        titulo += "\nMostrando 10. Escreva mais palavras para filtrar."
    botoes = [[{"text": f"{'🎵' if c else '⏳'} {t[:55]}", "callback_data": f"m:{v}"}]
              for v, t, c in achados[:10]]
    api("sendMessage", essencial=True, chat_id=CHAT, parse_mode="HTML",
        text=titulo + "\n\n🎵 baixada · ⏳ na fila", reply_markup={"inline_keyboard": botoes})


def em_paralelo(f, *a):
    """Roda sem travar os outros comandos (um envio pode demorar)."""
    def rodar():
        try:
            f(*a)
        except Exception as e:
            log(f"[telegram] {f.__name__}: {type(e).__name__}: {e}")
            enviar("❌ Algo deu errado. Tente de novo.")
    threading.Thread(target=rodar, daemon=True).start()


ACORDA = threading.Event()  # avisa o entregador que há música nova
ACORDA_RODADA = threading.Event()  # pede uma releitura da playlist antes da hora


def a_entregar():
    """Músicas no disco que ainda não chegaram ao chat; primeiro as que já têm balão aberto."""
    feitos, baloes = baixados(), ler(BALOES)
    r = []
    for cam in arquivos():
        vid, titulo, canal = dados_da_musica(cam)
        b = baloes.get(vid, {})
        if vid in feitos and not b.get("ok"):
            r.append(("mid" not in b, os.path.getmtime(cam), vid, cam, titulo, canal))
    return [x[2:] for x in sorted(r)]


def esperar_envios(maximo=2):
    """Contrapressão: só baixa mais quando o chat já recebeu quase tudo que está pronto."""
    menor, desde, avisei = None, time.time(), False
    while (n := len(a_entregar())) > maximo:
        if menor is None or n < menor:
            menor, desde = n, time.time()
        if time.time() - desde > 600:  # Telegram fora do ar: não trava os downloads para sempre
            log("envios parados há 10 min; baixando mesmo assim")
            break
        E["espera"] = n
        if n > 5 and not avisei:
            avisei = True
            enviar(f"⏸ <b>Pausei os downloads</b>\n{n} músicas já baixadas ainda não chegaram aqui. "
                   "Vou enviá-las primeiro e depois volto a baixar sozinho.")
        time.sleep(3)
    E["espera"] = 0
    if avisei:
        enviar("▶️ <b>Voltei a baixar</b>")


def entregador():
    """Thread que envia as músicas ao chat, sem atrasar os downloads."""
    adiadas, seguidas = {}, 0
    while True:
        try:
            lista = a_entregar()
            fila = [x for x in lista if adiadas.get(x[0], 0) < time.time()]
            if not fila or not E["videos"]:  # espera a playlist, que traz título e canal
                ACORDA.wait(15)
                ACORDA.clear()
                continue
            vid, cam, titulo, canal = fila[0]
            log(f"enviando ao chat: {vid} ({len(lista)} na fila)")
            E["envio"] = (titulo, 0, time.time())
            ok = entregar(vid, cam, titulo, canal, mudo=len(lista) > 3 or bool(E["fila"] and E["fila"][1] > 3))
            E["envio"] = None
            if ok:
                seguidas = 0
                E["progresso"] = time.time()
            else:
                seguidas += 1
                adiadas[vid] = time.time() + 60
                if seguidas >= 3:
                    time.sleep(60)
        except Exception as e:
            E["envio"] = None
            log(f"[entregador] {type(e).__name__}: {e}")
            time.sleep(30)


def teclado():
    """Botão que vai embaixo de cada música."""
    return {"inline_keyboard": [[{"text": "📂 Ver todas as músicas", "callback_data": "nova"}]]}


# ---------- /musicas ----------
POR_PAGINA = 8


def lista(pag=0, ordem="r"):
    """(texto, teclado) de uma página da lista. ordem: r = recentes, n = nome."""
    feitos, itens = baixados(), []
    for cam in arquivos():
        vid, titulo, _ = dados_da_musica(cam)
        if vid in feitos:
            itens.append((vid, titulo, os.path.getmtime(cam)))
    if not itens:
        return "📂 Ainda não há músicas no servidor.", {}
    itens.sort(key=(lambda x: -x[2]) if ordem == "r" else (lambda x: (palavras(x[1]), x[1])))
    ultima = (len(itens) - 1) // POR_PAGINA
    pag = min(max(pag, 0), ultima)
    L = [[{"text": f"🎵 {t[:60]}", "callback_data": f"m:{v}"}]
         for v, t, _ in itens[pag * POR_PAGINA:(pag + 1) * POR_PAGINA]]
    if ultima:
        def ir(rotulo, alvo):
            return {"text": rotulo, "callback_data": f"l:{alvo}:{ordem}" if 0 <= alvo <= ultima
                    and alvo != pag else "nada"}
        L.append([ir("⏮", 0), ir("◀️", pag - 1), {"text": f"{pag + 1}/{ultima + 1}", "callback_data": "nada"},
                  ir("▶️", pag + 1), ir("⏭", ultima)])
    L.append([{"text": "🔤 Ordenar por nome", "callback_data": "l:0:n"} if ordem == "r"
              else {"text": "🕒 Ver as mais recentes", "callback_data": "l:0:r"}])
    modo = "mais recentes primeiro" if ordem == "r" else "por nome"
    return (f"📂 <b>{len(itens)} músicas</b> · {modo}\nToque em uma para receber o arquivo.",
            {"inline_keyboard": L})


def mandar_lista(pag=0, ordem="r", mid=None):
    """Manda a lista, ou troca a página de uma lista já enviada (mid)."""
    texto, botoes = lista(pag, ordem)
    dados = {"chat_id": CHAT, "text": texto, "parse_mode": "HTML", **({"reply_markup": botoes} if botoes else {})}
    if mid:
        api("editMessageText", essencial=True, message_id=mid, **dados)
    else:
        api("sendMessage", essencial=True, **dados)


def alerta(chave, texto):
    """Mesmo alerta no máximo uma vez por dia."""
    vistos = ler(ALERTAS)
    if time.time() - vistos.get(chave, 0) > 86400 and enviar(f"🚨 <b>Alerta</b>\n{texto}"):
        vistos[chave] = time.time()
        gravar(ALERTAS, vistos)


# ---------- Arquivos de estado ----------
def ler(p):
    try:
        with open(p) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def gravar(p, d):
    with open(p + ".tmp", "w") as f:
        json.dump(d, f)
    os.replace(p + ".tmp", p)


def baixados():
    try:
        with open(ARCHIVE) as f:
            return {l.split()[1] for l in f if len(l.split()) == 2}
    except OSError:
        return set()


def arquivos():
    """Todos os .opus: dentro das pastas dos canais (e na raiz, os que ainda não foram organizados)."""
    r = []
    for pasta, _, nomes in os.walk(MUSICAS):
        r += [os.path.join(pasta, f) for f in nomes if f.endswith(".opus")]
    return r


# ---------- Pastas por canal: musicas/<Canal>/<Título> [id].opus ----------
def pasta_do_canal(canal):
    """Nome de pasta seguro a partir do nome do canal ("/" e afins viram caracteres parecidos)."""
    nome = sanitize_filename(canal or "").strip(" .")
    nome = nome.encode()[:100].decode("utf-8", "ignore").strip(" .")  # no máx. 100 bytes, sem cortar letra ao meio
    return nome or "Sem canal"


def tirar_pasta_vazia(cam):
    """Depois de apagar uma música: se a pasta do canal ficou vazia, apaga a pasta."""
    pasta = os.path.dirname(cam)
    if os.path.abspath(pasta) != os.path.abspath(MUSICAS):
        try:
            os.rmdir(pasta)  # só funciona se estiver vazia
        except OSError:
            pass


SEM_CANAL = set()  # ids cujo canal o YouTube não informou (não pergunta de novo a cada rodada)


def canal_do_video(vid):
    """Canal de um vídeo que não está mais na playlist (consulta rápida, sem baixar nada)."""
    try:
        with yt_dlp.YoutubeDL({"logger": Log(), "socket_timeout": 20, "noplaylist": True}) as y:
            info = y.extract_info(f"https://www.youtube.com/watch?v={vid}", download=False, process=False)
        return info.get("channel") or info.get("uploader") or ""
    except Exception as e:
        log(f"canal de {vid}: {limpar(e)}")
        return ""


def organizar():
    """Move para musicas/<Canal>/ as músicas que ainda estão soltas na raiz (as baixadas antes)."""
    movidas = 0
    for nome in sorted(os.listdir(MUSICAS)):
        cam = os.path.join(MUSICAS, nome)
        if not (nome.endswith(".opus") and os.path.isfile(cam)):
            continue
        vid = dados_da_musica(cam)[0]
        if not vid or vid in SEM_CANAL:
            continue
        canal = E["videos"].get(vid, {}).get("canal") or canal_do_video(vid)
        if not canal:
            SEM_CANAL.add(vid)
            continue
        destino = os.path.join(MUSICAS, pasta_do_canal(canal))
        os.makedirs(destino, exist_ok=True)
        os.replace(cam, os.path.join(destino, nome))  # mesmo disco: só troca o "endereço", não copia
        movidas += 1
    if movidas:
        log(f"organizadas {movidas} músicas em pastas por canal")


def achar(vid):
    """Caminho do arquivo .opus de um vídeo, ou None."""
    return next((c for c in arquivos() if dados_da_musica(c)[0] == vid), None)


def depois_de_apagar(vids):
    """Chamada pela página logo depois de apagar os arquivos de `vids` do disco.

    Tira esses ids do ARCHIVE (a lista de "já baixei" que o yt-dlp consulta):
    se o vídeo ainda estiver na playlist, a próxima rodada baixa de novo.
    Útil para refazer um download que veio com defeito.
    """
    tirar = set(vids)
    try:
        with open(ARCHIVE) as f:
            linhas = f.readlines()
    except OSError:
        return
    ficam = [l for l in linhas if len(p := l.split()) != 2 or p[1] not in tirar]
    if len(ficam) == len(linhas):
        return
    # gravação atômica: escreve ao lado e troca de uma vez (como em gravar())
    with open(ARCHIVE + ".tmp", "w") as f:
        f.writelines(ficam)
    os.replace(ARCHIVE + ".tmp", ARCHIVE)
    ACORDA_RODADA.set()  # não espera os 15 min: rebaixa já


# ---------- /status ----------
def le1(p):
    try:
        with open(p) as f:
            return f.read().strip()
    except OSError:
        return ""


def bateria():
    for p in glob.glob("/sys/class/power_supply/*"):
        if cap := le1(f"{p}/capacity"):
            st = {"Charging": "carregando", "Discharging": "⚠️ fora da tomada",
                  "Full": "cheia", "Not charging": "na tomada"}.get(le1(f"{p}/status"), "")
            return f"🔋 Bateria: {cap}% {st}".rstrip()


def temperatura():
    t = [int(x) / 1000 for p in glob.glob("/sys/class/thermal/thermal_zone*/temp")
         if re.fullmatch(r"\d+", x := le1(p))]
    t = [x for x in t if 10 < x < 120]
    return f" · {max(t):.0f} °C" if t else ""


def status():
    mem = dict(re.findall(r"^(\w+):\s+(\d+)", le1("/proc/meminfo"), re.M))
    total, livre = int(mem["MemTotal"]) * 1024, int(mem["MemAvailable"]) * 1024
    disco = shutil.disk_usage(MUSICAS)
    usado = 1 - disco.free / disco.total
    fs = arquivos()
    feitos, ids = baixados(), E["ids"]
    ok = sum(i in feitos for i in ids)
    agora = time.time()
    L = ["🟢 <b>Online</b>", "",
         "<b>Servidor</b>",
         f"⏱ Ligado há {tempo(float(le1('/proc/uptime').split()[0]))}",
         f"🧠 Memória: {tam(total - livre)} de {tam(total)}",
         f"⚙️ Carga da CPU: {os.getloadavg()[0] / os.cpu_count():.0%}{temperatura()}",
         f"💾 Disco: {tam(disco.free)} livres de {tam(disco.total)}", barra(usado)]
    if b := bateria():
        L.append(b)
    L += ["", "<b>Músicas</b>",
          f"🎵 {len(fs)} arquivos, {tam(sum(os.path.getsize(f) for f in fs))}"]
    if ids:
        L += [f"📚 {esc(E['playlist'])}: {ok} de {len(ids)} baixadas", barra(ok / len(ids))]
    if n := len(ler(FALHAS)):
        L.append(f"⚠️ {n} não puderam ser baixadas (tento de novo depois)")
    if n := len(a_entregar()):
        L.append(f"📤 {n} esperando envio ao chat")
    if E["ultima"]:
        L.append(f"✅ Última: {esc(E['ultima'][0])} (há {tempo(agora - E['ultima'][1])})")
    L += ["", "<b>Serviço</b>", f"🚀 Ativo há {tempo(agora - INICIO)}"]
    if a := E["atual"]:
        i, n, t0 = E["fila"] or (1, 1, agora)
        L += [f"⬇️ Baixando {i} de {n}: {esc(a['titulo'])}", barra(a["f"])]
        if i > 3:
            L.append(f"⏳ Fila termina em cerca de {tempo((agora - t0) / (i - 1) * (n - i + 1))}")
    elif E["espera"]:
        L.append(f"⏸ Enviando {E['espera']} músicas prontas antes de baixar mais")
    elif E["proxima"]:
        L.append(f"😴 Próxima checagem em {tempo(E['proxima'] - agora)}")
    if E["checada"]:
        L.append(f"🔄 Playlist lida há {tempo(agora - E['checada'])}")
    if E["erro"]:
        L.append(f"⚠️ Último erro: {esc(E['erro'])}")
    L.append(f"📦 yt-dlp {yt_dlp.version.__version__}")
    return "\n".join(L)


AJUDA = "<b>Comandos</b>\n/buscar nome - procura uma música e manda o arquivo\n/musicas - mostra a lista com todas as músicas\n/status - mostra se está tudo bem\n/ajuda - mostra esta lista\n\nVocê também pode só escrever o nome da música."


def atender():
    """Thread que ouve o Telegram. Só responde ao dono (TELEGRAM_CHAT_ID)."""
    fora = INICIO - ANTES
    oi = "🟢 <b>Serviço ligado</b>\n" + (
        f"Fiquei desligado por {tempo(fora)}. Continuo de onde parei.\n" if fora > 120 else "")
    while not enviar(oi + "Use /status para ver como estou."):
        time.sleep(30)
    api("setMyCommands", commands=[{"command": "buscar", "description": "Procurar uma música"},
                                   {"command": "musicas", "description": "Lista com todas as músicas"},
                                   {"command": "status", "description": "Estado do servidor e das músicas"},
                                   {"command": "ajuda", "description": "Lista de comandos"}])
    pos = 0
    while True:
        try:
            novos = api("getUpdates", espera=65, timeout=50, offset=pos, allowed_updates=["message", "callback_query"])
            if novos is None:
                time.sleep(10)
                continue
            for u in novos:
                pos = u["update_id"] + 1
                if c := u.get("callback_query"):  # toque num botão da busca
                    if str(c.get("from", {}).get("id")) == CHAT or str(
                            (c.get("message") or {}).get("chat", {}).get("id")) == CHAT:
                        botao = c.get("data") or ""
                        musica = re.fullmatch(r"m:([\w-]{11})", botao)
                        api("answerCallbackQuery", callback_query_id=c["id"],
                            **({"text": "Enviando a música..."} if musica else {}))
                        if musica:
                            em_paralelo(mandar_musica, musica[1])
                        elif pg := re.fullmatch(r"l:(\d{1,4}):([rn])", botao):
                            em_paralelo(mandar_lista, int(pg[1]), pg[2],
                                        (c.get("message") or {}).get("message_id"))
                        elif botao == "nova":
                            em_paralelo(mandar_lista)
                    continue
                m = u.get("message") or {}
                if str(m.get("chat", {}).get("id")) != CHAT or time.time() - m.get("date", 0) > 3600:
                    continue
                E["ultimo_mid"] = max(E["ultimo_mid"], m.get("message_id", 0))
                texto = m.get("text") or ""
                cmd, _, resto = texto.partition(" ")
                cmd = cmd.split("@")[0].lower()
                if cmd == "/status":
                    enviar(status())
                elif cmd in ("/musica", "/musicas"):
                    em_paralelo(buscar if resto.strip() else mandar_lista, *([resto] if resto.strip() else []))
                elif cmd == "/buscar":
                    em_paralelo(buscar, resto)
                elif texto and not cmd.startswith("/"):
                    em_paralelo(buscar, texto)
                elif cmd.startswith("/"):
                    enviar(AJUDA)
        except Exception as e:
            log(f"[telegram] erro ao atender: {type(e).__name__}: {e}")
            time.sleep(10)


# ---------- Acompanhamento ----------
def hora(t):
    return time.strftime("%H:%M:%S", time.gmtime(t - 3 * 3600))  # horário de Brasília


def acompanhamento():
    agora, L = time.time(), ["📊 <b>Acompanhamento</b>", ""]
    faltam = len(a_entregar())
    if E["espera"]:
        L.append("⏸ <b>Downloads em pausa</b> até o chat receber as músicas prontas")
    elif (a := E["atual"]) and E["fila"]:
        L += [f"⬇️ Baixando {E['fila'][0]} de {E['fila'][1]}: {esc((a['titulo'] or '?')[:80])}"]
    if e := E["envio"]:
        L += [f"📤 Enviando: {esc(e[0][:80])}", f"{barra(e[1])} · há {tempo(agora - e[2])}"]
    if faltam:
        L.append(f"📦 {faltam} prontas esperando envio")
    if E["ids"]:
        feitos, b = baixados(), ler(BALOES)
        ok = sum(i in feitos for i in E["ids"])
        L += ["", f"📚 Baixadas: {ok} de {len(E['ids'])}", barra(ok / len(E["ids"])),
              f"💬 No chat: {sum(bool(b.get(i, {}).get('ok')) for i in E['ids'])} de {len(E['ids'])}"]
    if E["erro"]:
        L.append(f"⚠️ {esc(E['erro'])}")
    if (p := agora - E["progresso"]) > 60:
        L.append(f"🐢 Sem avanço há {tempo(p)}")
    L += ["", f"🕒 Atualizado às {hora(agora)}", "<i>Se este horário parar, estou sem internet ou desligado.</i>"]
    return "\n".join(L)


def vigiar():
    """Thread que mantém o painel no fim do chat e avisa quando algo para ou volta."""
    mid, movido, avisei = ler(PAINEL).get("mid"), 0.0, False
    while True:
        try:
            gravar(VIVO, {"t": time.time()})
            faltam = len(a_entregar())
            if not (E["fila"] or faltam):
                E["progresso"] = time.time()
            if E["queda"]:
                ini, fim = E["queda"]
                if enviar(f"📡 <b>Fiquei sem internet</b>\nDas {hora(ini)[:5]} às {hora(fim)[:5]} "
                          f"({tempo(fim - ini)}). Já voltei e continuo de onde parei."):
                    E["queda"] = None
            parado = time.time() - E["progresso"]
            if parado > 600 and not avisei:
                avisei = bool(enviar(f"⚠️ <b>Estou parado há {tempo(parado)}</b>\n"
                                     f"Esperando: {'enviar ao chat' if E['espera'] or E['envio'] else 'baixar do YouTube'}\n"
                                     f"Último erro: {esc((E['falha_envio'] if E['espera'] or faltam else None) or E['erro'] or 'nenhum')}\nContinuo tentando sozinho."))
            elif avisei and parado < 60:
                avisei = not enviar("✅ <b>Voltei a funcionar</b>")

            grande = faltam > 2 or (E["fila"] and E["fila"][1] > 3)
            if grande:
                texto = acompanhamento()
                # chegou mensagem depois do painel: leva-o para o fim do chat
                mover = E["ultimo_mid"] > (mid or 0) and time.time() - movido > 45
                if mid and not mover:
                    if (editar(mid, texto) or {}).get("sumiu"):
                        mid = None
                elif novo := enviar(texto, mudo=True, essencial=False):
                    if mid:
                        api("deleteMessage", chat_id=CHAT, message_id=mid)
                    mid, movido = novo, time.time()
                    gravar(PAINEL, {"mid": mid})
            elif mid:
                if editar_final(mid, "✅ <b>Tudo em dia</b>\nTodas as músicas prontas já estão no chat.\n"
                                f"🕒 {hora(time.time())[:5]}") is not None:
                    mid = None
                    gravar(PAINEL, {})
        except Exception as e:
            log(f"[vigiar] {type(e).__name__}: {e}")
        time.sleep(15)


# ---------- Página de músicas ----------
class Pagina(BaseHTTPRequestHandler):
    """Lista, toca, baixa e apaga. Quem limita o acesso é o Tailscale."""
    protocol_version = "HTTP/1.1"
    timeout = 60

    def log_message(self, *a): pass

    def responder(self, corpo, tipo, cod=200):
        self.send_response(cod)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(corpo)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(corpo)

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        try:
            url = urllib.parse.urlsplit(self.path)
            if url.path == "/":
                with open(PAGINA, "rb") as f:
                    self.responder(f.read(), "text/html; charset=utf-8")
            elif url.path == "/api":
                self.responder(json.dumps(self.lista()).encode(), "application/json")
            elif m := re.fullmatch(r"/a/([\w-]{11})", url.path):
                self.audio(m[1], "baixar=1" in url.query)
            elif url.path == "/zip":
                ids = urllib.parse.parse_qs(url.query).get("ids", [""])[0].split(",")
                self.zip([i for i in ids if re.fullmatch(r"[\w-]{11}", i)])
            else:
                self.responder(b"nao encontrado", "text/plain", 404)
        except (ConnectionError, TimeoutError):
            self.close_connection = True

    def do_POST(self):
        try:
            if urllib.parse.urlsplit(self.path).path != "/apagar":
                return self.responder(b"nao encontrado", "text/plain", 404)
            # Proteção contra CSRF: outro site aberto no seu navegador não consegue
            # mandar JSON para cá sem o "preflight" do CORS, que este servidor não
            # aprova. E, se vier Origin, ele tem que ser este mesmo endereço.
            tipo = self.headers.get("Content-Type", "").split(";")[0].strip()
            origem = urllib.parse.urlsplit(self.headers.get("Origin", "")).hostname
            if tipo != "application/json" or (
                    origem and origem != self.headers.get("Host", "").rsplit(":", 1)[0]):
                return self.responder(b"recusado", "text/plain", 403)
            n = int(self.headers.get("Content-Length") or 0)
            if not 0 < n <= 100_000:
                return self.responder(b"corpo invalido", "text/plain", 400)
            try:
                ids = json.loads(self.rfile.read(n)).get("ids")
            except (ValueError, AttributeError):
                ids = None
            if not isinstance(ids, list) or not all(
                    isinstance(i, str) and re.fullmatch(r"[\w-]{11}", i) for i in ids):
                return self.responder(b"ids invalidos", "text/plain", 400)
            apagados = []
            for vid in dict.fromkeys(ids):
                if cam := achar(vid):
                    os.remove(cam)
                    tirar_pasta_vazia(cam)
                    apagados.append(vid)
            if apagados:
                depois_de_apagar(apagados)
                log(f"[pagina] apagadas {len(apagados)}: {', '.join(apagados)}")
            self.responder(json.dumps({"apagados": apagados}).encode(), "application/json")
        except (ConnectionError, TimeoutError):
            self.close_connection = True

    def zip(self, ids):
        """Várias músicas num .zip, montado enquanto é enviado (sem arquivo temporário)."""
        cams = [(v, c) for v in dict.fromkeys(ids) if (c := achar(v)) and v in baixados()]
        if not cams:
            return self.responder(b"nao encontrado", "text/plain", 404)
        self.send_response(200)
        self.send_header("Content-Type", "application/zip")
        self.send_header("Content-Disposition",
                         f'attachment; filename="musicas-{time.strftime("%Y%m%d-%H%M")}.zip"')
        # tamanho desconhecido de antemão: o fim do arquivo é o fim da conexão
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True
        if self.command == "HEAD":
            return
        usados = set()
        # ZIP_STORED: Opus já é comprimido, comprimir de novo só gastaria CPU
        with zipfile.ZipFile(self.wfile, "w", zipfile.ZIP_STORED) as z:
            for vid, cam in cams:
                pasta = pasta_do_canal(dados_da_musica(cam)[2])
                nome = base = pasta + "/" + os.path.basename(cam).replace(f" [{vid}]", "")
                k = 2
                while nome in usados:
                    nome, k = f"{base[:-5]} ({k}).opus", k + 1
                usados.add(nome)
                z.write(cam, nome)

    def lista(self):
        feitos, r = baixados(), []
        for cam in arquivos():
            vid, titulo, canal = dados_da_musica(cam)
            if vid in feitos:
                r.append({"id": vid, "titulo": titulo, "canal": canal, "tam": os.path.getsize(cam),
                          "ts": os.path.getmtime(cam)})
        return r

    def audio(self, vid, baixar):
        cam = achar(vid)
        if not cam or vid not in baixados():
            return self.responder(b"nao encontrado", "text/plain", 404)
        total = os.path.getsize(cam)
        ini, fim, cod = 0, total - 1, 200
        # Range: permite avançar a música e retomar downloads
        if m := re.fullmatch(r"bytes=(\d*)-(\d*)", self.headers.get("Range", "")):
            if m[1]:
                ini, fim = int(m[1]), min(int(m[2] or fim), fim)
            elif m[2]:
                ini = max(total - int(m[2]), 0)
            if ini > fim:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{total}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            if m[1] or m[2]:
                cod = 206
        self.send_response(cod)
        self.send_header("Content-Type", "audio/ogg")
        self.send_header("Content-Length", str(fim - ini + 1))
        self.send_header("Accept-Ranges", "bytes")
        if cod == 206:
            self.send_header("Content-Range", f"bytes {ini}-{fim}/{total}")
        if baixar:
            nome = os.path.basename(cam).replace(f" [{vid}]", "")
            self.send_header("Content-Disposition",
                             f"attachment; filename*=UTF-8''{urllib.parse.quote(nome)}")
        self.end_headers()
        if self.command == "HEAD":
            return
        with open(cam, "rb") as f:
            f.seek(ini)
            falta = fim - ini + 1
            while falta > 0 and (b := f.read(min(65536, falta))):
                self.wfile.write(b)
                falta -= len(b)


def pagina():
    ThreadingHTTPServer(("0.0.0.0", 8080), Pagina).serve_forever()


# ---------- Download ----------
class Log:
    def debug(self, m): pass
    def info(self, m): pass
    def warning(self, m): log("AVISO", m)
    def error(self, m): log(m)


class Progresso:
    """O balão de uma música: preparar (até 10%), baixar (60%), converter (65%), enviar (100%)."""
    def __init__(self, vid, i, n, titulo):
        self.vid, self.i, self.n, self.ult, self.etapa = vid, i, n, 0, ""
        self.mid = balao(vid).get("mid")  # continua no mesmo balão após reinício
        self.titulo, self.canal = titulo, E["videos"].get(vid, {}).get("canal", "")

    def texto(self, texto, final=False):
        self.ult = time.time()
        if self.mid and not final:
            return pintar(self.mid, texto)
        estado = editar_final(self.mid, texto) if self.mid else {"sumiu": True}
        if estado is None or estado.get("sumiu"):
            # em filas grandes, as mensagens chegam sem som
            if novo := enviar(texto, mudo=self.n > 3, essencial=final):
                self.mid = novo
                balao(self.vid, mid=novo)

    def passo(self, etapa, f, detalhe=""):
        # mudança de etapa aparece na hora; dentro da mesma etapa, a cada 3 s
        if etapa == self.etapa and time.time() - self.ult < 3:
            return
        self.etapa = etapa
        pos = f" · {self.i} de {self.n}" if self.n > 1 else ""
        E["atual"] = {"titulo": self.titulo, "f": f}
        self.texto(andamento(f"<b>{etapa}</b>{pos}", self.titulo, self.canal, f, detalhe))

    def sem_internet(self):
        self.etapa = ""
        self.texto(f"📡 <b>Internet caiu</b>\n🎵 {esc(self.titulo)}\nVou continuar sozinho assim que voltar.")

    def descartar(self):
        if self.mid:
            api("deleteMessage", chat_id=CHAT, message_id=self.mid)
            balao(self.vid, mid=None)

    def baixando(self, d):
        try:
            E["progresso"] = time.time()
            feito = d.get("downloaded_bytes") or 0
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            if d["status"] == "finished":
                return self.passo("🔄 Convertendo para Opus", 0.6)
            if d["status"] != "downloading":
                return
            f = min(feito / total, 1) if total else 0
            det = [f"{tam(feito)} de {tam(total)}" if total else tam(feito)]
            if d.get("speed"):
                det.append(f"{tam(d['speed'])}/s")
            self.passo("⬇️ Baixando", 0.1 + 0.5 * f, " · ".join(det))
            E["atual"] = {"titulo": self.titulo, "f": 0.1 + 0.5 * f}
        except Exception as e:
            log(f"[progresso] {type(e).__name__}: {e}")

    def pronto(self):
        self.passo("📤 Na fila para enviar ao chat", 0.65)
        ACORDA.set()


REDE = re.compile(r"timed out|resolve|unreachable|Connection (reset|refused|aborted)|"
                  r"Network is|No route|RemoteDisconnected|IncompleteRead|Remote end closed|EOF occurred|HTTP Error 5\d\d|Temporary failure", re.I)
BLOQUEIO = re.compile(r"not a bot|HTTP Error 429|Too Many Requests|rate.?limit", re.I)
AGENDADO = re.compile(r"Premieres in|will begin in|live event", re.I)


def limpar(e):
    s = re.sub(r"\x1b\[[0-9;]*m", "", str(e))
    s = re.sub(r"^ERROR:\s*(\[[^\]]+\]\s*)?([\w-]{11}:\s*)?", "", s)
    return re.sub(r"\s+", " ", s.split("; please report")[0])[:250]


def listar():
    """Devolve [(id, título)] da playlist, sem os vídeos privados ou apagados."""
    with yt_dlp.YoutubeDL({"extract_flat": "in_playlist", "logger": Log(), "socket_timeout": 30}) as y:
        info = y.extract_info(PLAYLIST, download=False)
    E["playlist"] = info.get("title") or "playlist"
    vistos = {}
    for v in info.get("entries") or [info]:
        if v and v.get("title") not in ("[Private video]", "[Deleted video]"):
            vistos.setdefault(v["id"], v.get("title") or v["id"])
            E["videos"][v["id"]] = {"titulo": v.get("title") or v["id"],
                                    "canal": v.get("channel") or v.get("uploader") or ""}
    return list(vistos.items())


def baixar(vid, p):
    """Baixa um vídeo. Devolve (info, caminho); caminho None = recusado pelo filtro."""
    pasta = pasta_do_canal(E["videos"].get(vid, {}).get("canal"))
    filtro = "!is_live & !is_upcoming"
    if LICENCA != "off":
        filtro += " & license ~= '(?i)creative commons'"
    opc = {"format": "bestaudio/best", "download_archive": ARCHIVE, "noplaylist": True,
           # "%" vira "%%": no outtmpl, % sozinho é o começo de um campo do yt-dlp
           "outtmpl": f"{MUSICAS}/{pasta.replace('%', '%%')}/%(title).180B [%(id)s].%(ext)s",
           "match_filter": match_filter_func(filtro), "socket_timeout": 30, "retries": 3,
           "sleep_interval": 3, "max_sleep_interval": 10, "noprogress": True, "logger": Log(),
           "progress_hooks": [p.baixando],
           "postprocessors": [{"key": "FFmpegExtractAudio", "preferredcodec": "opus",
                               "preferredquality": "0"}]}
    with yt_dlp.YoutubeDL(opc) as y:
        info = y.extract_info(f"https://www.youtube.com/watch?v={vid}") or {}
    cam = ((info.get("requested_downloads") or [{}])[0]).get("filepath")
    return info, cam if cam and os.path.exists(cam) else None


def baixar_insistindo(vid, p):
    """Se a internet cair, espera e continua a mesma música (por até 2 horas)."""
    limite = time.time() + 7200
    while True:
        try:
            p.passo("🔎 Preparando", 0.03)
            r = baixar(vid, p)
            E["erro"] = None
            return r
        except Exception as e:
            if not REDE.search(str(e)) or time.time() > limite:
                raise
            E["erro"] = "internet caiu, tentando de novo"
            log(f"sem internet em {vid}: {limpar(e)}")
            p.sem_internet()
            time.sleep(30)


def rodada():
    """Baixa tudo o que falta. Devolve quantos segundos esperar até a próxima."""
    try:
        itens = listar()
    except Exception as e:
        E["erro"] = limpar(e)
        log("falha ao ler a playlist:", E["erro"])
        if not REDE.search(E["erro"]):
            alerta("playlist", f"Não consegui ler a playlist.\n{esc(E['erro'])}")
            return INTERVALO
        return 60
    E["ids"], E["checada"] = [i for i, _ in itens], time.time()
    E["erro"] = None
    try:
        organizar()
    except Exception as e:
        log(f"falha ao organizar as pastas: {limpar(e)}")
    falhas, feitos = ler(FALHAS), baixados()
    # esquece falhas de vídeos que saíram da playlist
    falhas = {k: v for k, v in falhas.items() if k in E["ids"] and k not in feitos}
    gravar(FALHAS, falhas)
    pend = [(i, t) for i, t in itens
            if i not in feitos and falhas.get(i, {}).get("quando", 0) < time.time()]
    n = len(pend)
    log(f"playlist: {len(itens)} itens, {n} para baixar")
    if n > 3:
        enviar(f"📥 <b>{n} músicas para baixar</b>\nOs avisos desta fila virão sem som. "
               "Acompanhe com /status.")
    bons = ruins = 0
    t0, espera = time.time(), INTERVALO
    for i, (vid, titulo) in enumerate(pend, 1):
        if shutil.disk_usage(MUSICAS).free < ESPACO_MINIMO:
            E["erro"] = "disco quase cheio"
            alerta("disco", "Disco quase cheio: parei de baixar. Libere espaço no servidor.")
            break
        E["fila"], E["atual"] = (i, n, t0), None
        esperar_envios()
        E["atual"] = {"titulo": titulo, "f": 0}
        p = Progresso(vid, i, n, titulo)
        log(f"[{i}/{n}] {vid} {titulo}")
        try:
            info, cam = baixar_insistindo(vid, p)
            if cam:
                bons += 1
                falhas.pop(vid, None)
                E["ultima"] = (info.get("title"), time.time())
                p.pronto()
                gravar(FALHAS, falhas)
            else:
                p.descartar()
            # recusado pelo filtro (live ou licença): olha de novo na próxima checagem
        except Exception as e:
            msg = E["erro"] = limpar(e)
            log(f"falha em {vid}: {msg}")
            if REDE.search(msg):
                espera = 60
                break  # 2 h sem internet: relê a playlist e tenta de novo
            if BLOQUEIO.search(msg):
                enviar("🚧 <b>O YouTube limitou os downloads</b>\nVou esperar 1 hora e tentar de novo.")
                espera = 3600
                break
            if "HTTP Error 403" in msg:
                alerta("403", "Erro 403 do YouTube. Se continuar, atualize a imagem do projeto.")
            ruins += 1
            q = falhas.get(vid, {}).get("n", 0) + 1
            # nova tentativa em 1h, 2h, 4h... até 1 dia
            falhas[vid] = {"n": q, "quando": time.time() + min(3600 * 2 ** (q - 1), 86400)}
            gravar(FALHAS, falhas)
            if AGENDADO.search(msg):
                p.descartar()
            else:
                p.texto(f"❌ <b>Não consegui baixar</b>\n🎵 {esc(titulo)}\n{esc(msg)}\n"
                          f"🔗 https://youtu.be/{vid}", final=True)
        finally:
            E["atual"] = None
    E["fila"] = None
    if n > 3:
        resto = n - bons - ruins
        enviar(f"🏁 <b>Fila encerrada</b>\n✅ {bons} baixadas\n❌ {ruins} falharam"
               + (f"\n⏭ {resto} ficaram para depois" if resto else ""))
    return espera


def main():
    global ANTES
    os.makedirs(MUSICAS, exist_ok=True)
    ANTES = ler(VIVO).get("t", INICIO)
    for f in (atender, entregador, pagina, pintor, vigiar):
        threading.Thread(target=f, daemon=True).start()
    while True:
        espera = INTERVALO
        ACORDA_RODADA.clear()  # um pedido feito durante a rodada não se perde
        try:
            espera = rodada()
        except Exception as e:
            E["atual"] = E["fila"] = None
            E["erro"] = limpar(e)
            log(f"erro inesperado: {type(e).__name__}: {E['erro']}")
            alerta("inesperado", f"Erro inesperado: {esc(E['erro'])}")
        E["proxima"] = time.time() + espera
        ACORDA_RODADA.wait(espera)  # dorme, mas acorda se a página apagar algo


if __name__ == "__main__":
    main()
