import socket
import threading
from datetime import datetime

HOST = "0.0.0.0"
PORT = 5000

SERVIDORES = [
    {"nombre": "JAVA", "host": "172.31.20.229", "port": 6001},
    {"nombre": "PYTHON", "host": "172.31.18.138", "port": 6002},
]

# Exclusion mutua para proteger los contadores de carga entre hilos
lock = threading.Lock()
cargas_activas = {"JAVA": 0, "PYTHON": 0}
totales_atendidas = {"JAVA": 0, "PYTHON": 0}
ultimo_desempate = 1


def hora():
    return datetime.now().strftime("%H:%M:%S.%f")[:-3]


def seleccionar_servidor(excluidos=None):
    global ultimo_desempate
    excluidos = excluidos or set()

    with lock:
        candidatos = [s for s in SERVIDORES if s["nombre"] not in excluidos]
        if not candidatos:
            return None, dict(cargas_activas)

        # Algoritmo Least Connections (menor numero de conexiones activas)
        min_carga = min(cargas_activas[s["nombre"]] for s in candidatos)
        empatados = [s for s in candidatos if cargas_activas[s["nombre"]] == min_carga]

        if len(empatados) == 1:
            elegido = empatados[0]
        else:
            ultimo_desempate = (ultimo_desempate + 1) % len(empatados)
            elegido = empatados[ultimo_desempate]

        cargas_activas[elegido["nombre"]] += 1
        return elegido, dict(cargas_activas)


def liberar_servidor(nombre, exito=True):
    with lock:
        cargas_activas[nombre] = max(0, cargas_activas[nombre] - 1)
        if exito:
            totales_atendidas[nombre] += 1
        return dict(cargas_activas), dict(totales_atendidas)


def enviar_a_nodo(servidor, peticion):
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.settimeout(5)
        s.connect((servidor["host"], servidor["port"]))
        s.sendall((peticion + "\n").encode("utf-8"))
        archivo = s.makefile("r", encoding="utf-8")
        resp = archivo.readline().strip()
        if not resp:
            raise ConnectionError("Respuesta vacia del nodo")
        return resp


def manejar_cliente(conn, addr):
    try:
        with conn:
            archivo = conn.makefile("r", encoding="utf-8")
            peticion = archivo.readline().strip()
            if not peticion:
                return

            excluidos = set()
            respuesta = None

            while len(excluidos) < len(SERVIDORES):
                servidor, cargas = seleccionar_servidor(excluidos)
                if not servidor:
                    break

                nombre = servidor["nombre"]
                print(
                    f"[{hora()}] Cliente {addr[0]} -> '{peticion}' | "
                    f"Activas: {cargas} -> Enrutado a [{nombre}]",
                    flush=True,
                )

                try:
                    respuesta = enviar_a_nodo(servidor, peticion)
                    cargas_fin, totales = liberar_servidor(nombre, exito=True)
                    print(
                        f"[{hora()}] Respuesta [{nombre}]: {respuesta} | "
                        f"Activas: {cargas_fin} | Acumulado: {totales}",
                        flush=True,
                    )
                    break
                except Exception as e:
                    liberar_servidor(nombre, exito=False)
                    excluidos.add(nombre)
                    print(
                        f"[{hora()}] [ALERTA FAILOVER] Nodo [{nombre}] caido ({e}). "
                        f"Redirigiendo al otro servidor...",
                        flush=True,
                    )

            if respuesta is None:
                respuesta = "ERROR&Ningun servidor de aplicacion esta disponible&ORQUESTADOR"

            conn.sendall((respuesta + "\n").encode("utf-8"))
    except Exception as e:
        print(f"[{hora()}] Error atendiendo a {addr}: {e}", flush=True)


def main():
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as srv:
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind((HOST, PORT))
        srv.listen(100)
        print(f"[{hora()}] ORQUESTADOR (Least Connections + Failover) en {HOST}:{PORT}", flush=True)
        for s in SERVIDORES:
            print(f"   -> Nodo registrado: {s['nombre']} ({s['host']}:{s['port']})", flush=True)

        while True:
            conn, addr = srv.accept()
            t = threading.Thread(target=manejar_cliente, args=(conn, addr), daemon=True)
            t.start()


if __name__ == "__main__":
    main()