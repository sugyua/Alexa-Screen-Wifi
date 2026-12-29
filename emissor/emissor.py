#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Emissor Alexa Screen Wi-Fi — roda no PC Windows e manda a tela p/ a Echo.

O que ele faz (e o que NÃO faz):
  - Captura um monitor (ou recorte) e serve como MJPEG na rede local.
  - A Echo mostra em tela cheia; toque nela volta como clique aqui.
  - NÃO cria monitor novo no Windows: é espelho/recorte de tela existente.
    Monitor estendido de verdade = spacedesk (ver docs/DECISAO.md).

Uso:
  python emissor.py                 # monitor 1, porta 8791
  python emissor.py --monitor 2 --fps 20 --qualidade 70
  python emissor.py --recorte 0,0,1280,800
  python emissor.py --teste         # frames sintéticos (sem captura)

Dependências no Windows: mss + Pillow  (pip install mss pillow)
No modo --teste só Pillow. Servidor HTTP é só biblioteca padrão.
"""
import argparse
import io
import json
import socket
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

try:
    from PIL import Image, ImageDraw
except ImportError:
    print("Falta o Pillow. Instale:  pip install pillow mss")
    sys.exit(1)

CFG = {}


def ip_local():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except OSError:
        return "127.0.0.1"


# ---------------------------------------------------------------- captura

class FonteTeste:
    """Frames sintéticos 1280x800 p/ testar sem capturar tela."""

    def __init__(self):
        self.n = 0
        self.regiao = {"left": 0, "top": 0, "width": 1280, "height": 800}

    def monitores(self):
        return [self.regiao]

    def capturar(self):
        self.n += 1
        img = Image.new("RGB", (1280, 800), (10, 10, 12))
        d = ImageDraw.Draw(img)
        x = (self.n * 17) % 1100
        d.rectangle([x, 300, x + 180, 480], fill=(225, 6, 0))
        d.text((40, 40), f"ALEXA SCREEN - TESTE  frame {self.n}", fill=(255, 255, 255))
        d.text((40, 70), time.strftime("%H:%M:%S"), fill=(180, 180, 180))
        return img


class FonteTela:
    """Captura de verdade via mss (Windows)."""

    def __init__(self, monitor, recorte):
        try:
            import mss
        except ImportError:
            print("Falta o mss. Instale:  pip install mss pillow")
            sys.exit(1)
        self._mss_mod = mss
        with mss.mss() as sct:
            self._monitores = [dict(m) for m in sct.monitors]
        # monitors[0] = área virtual inteira; 1..N = cada monitor
        if recorte:
            x, y, w, h = recorte
            self.regiao = {"left": x, "top": y, "width": w, "height": h}
        else:
            idx = monitor if 1 <= monitor < len(self._monitores) else 1
            self.regiao = dict(self._monitores[idx])
        self._local = threading.local()

    def monitores(self):
        return self._monitores

    def capturar(self):
        sct = getattr(self._local, "sct", None)
        if sct is None:
            sct = self._mss_mod.mss()
            self._local.sct = sct
        shot = sct.grab(self.regiao)
        return Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")


def para_jpeg(img):
    largura_max = CFG["largura"]
    if img.width > largura_max:
        altura = round(img.height * largura_max / img.width)
        img = img.resize((largura_max, altura), Image.BILINEAR)
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=CFG["qualidade"])
    return buf.getvalue()


# ---------------------------------------------------------------- clique

def clicar(x_rel, y_rel):
    """Toque na Echo -> clique no PC, dentro da região capturada."""
    reg = CFG["fonte"].regiao
    x = int(reg["left"] + x_rel * reg["width"])
    y = int(reg["top"] + y_rel * reg["height"])
    if sys.platform.startswith("win"):
        import ctypes

        user32 = ctypes.windll.user32
        user32.SetCursorPos(x, y)
        user32.mouse_event(0x0002, 0, 0, 0, 0)  # LEFTDOWN
        user32.mouse_event(0x0004, 0, 0, 0, 0)  # LEFTUP
        return {"ok": True, "x": x, "y": y}
    return {"ok": False, "motivo": "clique só no Windows", "x": x, "y": y}


# ---------------------------------------------------------------- servidor

class Manipulador(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):  # silêncio no console
        pass

    def _json(self, obj, codigo=200):
        corpo = json.dumps(obj).encode("utf-8")
        self.send_response(codigo)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(corpo)))
        self.end_headers()
        self.wfile.write(corpo)

    def do_GET(self):
        if self.path.startswith("/stream.mjpg"):
            self._stream()
        elif self.path.startswith("/info"):
            fonte = CFG["fonte"]
            self._json({
                "app": "Alexa Screen Wi-Fi",
                "modo": CFG["modo"],
                "regiao": fonte.regiao,
                "monitores": fonte.monitores(),
                "fps_alvo": CFG["fps"],
                "qualidade": CFG["qualidade"],
                "monitor_novo_no_windows": False,
            })
        elif self.path == "/" or self.path.startswith("/index"):
            corpo = (
                "<!doctype html><meta charset=utf-8>"
                "<title>Alexa Screen</title>"
                "<body style='background:#000;margin:0'>"
                "<img src='/stream.mjpg' style='width:100vw;height:100vh;object-fit:contain'>"
            ).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(corpo)))
            self.end_headers()
            self.wfile.write(corpo)
        else:
            self._json({"erro": "rota não encontrada"}, 404)

    def do_POST(self):
        if not self.path.startswith("/clique"):
            self._json({"erro": "rota não encontrada"}, 404)
            return
        try:
            tamanho = int(self.headers.get("Content-Length") or 0)
            dados = json.loads(self.rfile.read(tamanho) or b"{}")
            x = min(max(float(dados["x"]), 0.0), 1.0)
            y = min(max(float(dados["y"]), 0.0), 1.0)
            self._json(clicar(x, y))
        except Exception as e:  # noqa: BLE001 - erro claro p/ o cliente
            self._json({"ok": False, "erro": str(e)}, 400)

    def _stream(self):
        self.send_response(200)
        self.send_header(
            "Content-Type", "multipart/x-mixed-replace; boundary=frame")
        self.send_header("Cache-Control", "no-cache, no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        intervalo = 1.0 / max(CFG["fps"], 1)
        try:
            while True:
                inicio = time.time()
                jpeg = para_jpeg(CFG["fonte"].capturar())
                cab = (b"--frame\r\nContent-Type: image/jpeg\r\n"
                       b"Content-Length: " + str(len(jpeg)).encode()
                       + b"\r\n\r\n")
                self.wfile.write(cab + jpeg + b"\r\n")
                resto = intervalo - (time.time() - inicio)
                if resto > 0:
                    time.sleep(resto)
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass  # Echo desconectou; normal


def main():
    ap = argparse.ArgumentParser(description="Emissor Alexa Screen Wi-Fi")
    ap.add_argument("--porta", type=int, default=8791)
    ap.add_argument("--monitor", type=int, default=1,
                    help="1..N (0 = área virtual inteira, via --recorte)")
    ap.add_argument("--recorte", default="",
                    help="x,y,largura,altura em pixels do desktop")
    ap.add_argument("--fps", type=int, default=15)
    ap.add_argument("--qualidade", type=int, default=70, help="JPEG 10-95")
    ap.add_argument("--largura", type=int, default=1280,
                    help="largura máxima enviada (Echo = 1280)")
    ap.add_argument("--teste", action="store_true",
                    help="frames sintéticos, sem capturar a tela")
    args = ap.parse_args()

    recorte = None
    if args.recorte:
        recorte = tuple(int(v) for v in args.recorte.split(","))

    CFG.update({
        "fps": args.fps,
        "qualidade": min(max(args.qualidade, 10), 95),
        "largura": args.largura,
        "modo": "teste" if args.teste else "tela",
        "fonte": FonteTeste() if args.teste else FonteTela(args.monitor, recorte),
    })

    servidor = ThreadingHTTPServer(("0.0.0.0", args.porta), Manipulador)
    ip = ip_local()
    print("=" * 56)
    print("  ALEXA SCREEN WI-FI — emissor ligado")
    print(f"  Na Echo, conecte em:  {ip}:{args.porta}")
    print(f"  (ou no navegador:     http://{ip}:{args.porta}/)")
    print(f"  Modo: {CFG['modo']} | região: {CFG['fonte'].regiao}")
    print("  Ctrl+C para desligar.")
    print("=" * 56)
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        print("\nEmissor desligado.")


if __name__ == "__main__":
    main()
