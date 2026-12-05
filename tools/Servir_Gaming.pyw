# -*- coding: utf-8 -*-
"""
Servir_Gaming.pyw : partage ton dossier « Gaming » sur ton Wi-Fi le temps du transfert vers Odin Setup.

- Double-clique, vérifie le dossier, clique « Démarrer ».
- Sur le téléphone / la console : Odin Setup → « Récupérer depuis mon PC », entre l'adresse et le code affichés ici.
- Le serveur exige le code à chaque requête, ne sert que le contenu du dossier choisi et s'arrête tout seul au bout de 60 min.
- Au premier démarrage, Windows demande d'autoriser le pare-feu : choisis « Réseaux privés ».
"""
import json
import os
import secrets
import socket
import threading
import time
import tkinter as tk
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from tkinter import filedialog, messagebox
from urllib.parse import parse_qs, urlparse

PORT = 8765
AUTO_STOP_MIN = 60
DEFAULT_DIR = os.path.join(os.path.expanduser("~"), "Downloads", "Gaming")


def local_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def build_manifest(root):
    files = []
    for base, _dirs, names in os.walk(root):
        for n in names:
            full = os.path.join(base, n)
            rel = os.path.relpath(full, root).replace(os.sep, "/")
            try:
                files.append({"p": rel, "s": os.path.getsize(full)})
            except OSError:
                pass
    files.sort(key=lambda f: f["p"].lower())
    return {"name": os.path.basename(root), "files": files}


def make_handler(root, code):
    root_real = os.path.realpath(root)
    state = {"fails": 0, "locked_until": 0.0}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):  # silencieux
            pass

        def _deny(self, status=403, msg="refusé"):
            self.send_response(status)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write(msg.encode("utf-8"))

        def do_GET(self):
            u = urlparse(self.path)
            q = parse_qs(u.query)
            now = time.time()
            if now < state["locked_until"]:
                return self._deny(429, "trop d'essais, attends une minute")
            if not secrets.compare_digest(q.get("code", [""])[0], code):
                state["fails"] += 1
                if state["fails"] >= 5:
                    state["fails"] = 0
                    state["locked_until"] = now + 60
                return self._deny()
            state["fails"] = 0
            if u.path == "/manifest":
                data = json.dumps(build_manifest(root_real)).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            elif u.path == "/file":
                rel = q.get("p", [""])[0]
                full = os.path.realpath(os.path.join(root_real, rel.replace("/", os.sep)))
                if not (full == root_real or full.startswith(root_real + os.sep)) or not os.path.isfile(full):
                    return self._deny(404, "introuvable")
                size = os.path.getsize(full)
                self.send_response(200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Length", str(size))
                self.end_headers()
                with open(full, "rb") as f:
                    while True:
                        chunk = f.read(1 << 20)
                        if not chunk:
                            break
                        try:
                            self.wfile.write(chunk)
                        except (BrokenPipeError, ConnectionResetError):
                            return
            else:
                self._deny(404, "introuvable")

    return Handler


class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Servir Gaming → Odin Setup")
        self.geometry("520x300")
        self.server = None
        self.deadline = 0.0
        self.dir_var = tk.StringVar(value=DEFAULT_DIR)
        self.info = tk.StringVar(value="Arrêté.")
        tk.Label(self, text="Dossier à partager :").pack(anchor="w", padx=12, pady=(12, 0))
        row = tk.Frame(self)
        row.pack(fill="x", padx=12)
        tk.Entry(row, textvariable=self.dir_var).pack(side="left", fill="x", expand=True)
        tk.Button(row, text="Parcourir…", command=self.browse).pack(side="left", padx=(6, 0))
        self.btn = tk.Button(self, text="Démarrer", height=2, command=self.toggle)
        self.btn.pack(fill="x", padx=12, pady=12)
        tk.Label(self, textvariable=self.info, justify="left", font=("Consolas", 14)).pack(anchor="w", padx=12)
        tk.Label(
            self, justify="left", fg="#555",
            text="Les deux appareils doivent être sur le même Wi-Fi.\nLe partage s'arrête seul après 60 min ou quand tu fermes la fenêtre.",
        ).pack(anchor="w", padx=12, pady=12)
        self.protocol("WM_DELETE_WINDOW", self.on_close)
        self.after(1000, self.tick)

    def browse(self):
        d = filedialog.askdirectory(initialdir=self.dir_var.get())
        if d:
            self.dir_var.set(d)

    def toggle(self):
        if self.server:
            return self.stop()
        root = self.dir_var.get()
        if not os.path.isdir(root):
            return messagebox.showerror("Dossier introuvable", root)
        code = "".join(secrets.choice("0123456789") for _ in range(6))
        try:
            self.server = ThreadingHTTPServer(("0.0.0.0", PORT), make_handler(root, code))
        except OSError as e:
            return messagebox.showerror("Port occupé", str(e))
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.deadline = time.time() + AUTO_STOP_MIN * 60
        self.btn.config(text="Arrêter")
        self.info.set(f"Adresse : {local_ip()}:{PORT}\nCode    : {code}")

    def stop(self):
        if self.server:
            self.server.shutdown()
            self.server.server_close()
            self.server = None
        self.btn.config(text="Démarrer")
        self.info.set("Arrêté.")

    def tick(self):
        if self.server and time.time() > self.deadline:
            self.stop()
        self.after(1000, self.tick)

    def on_close(self):
        self.stop()
        self.destroy()


if __name__ == "__main__":
    App().mainloop()
