import socket
import threading
from datetime import datetime
from decimal import Decimal, InvalidOperation
import pymysql

HOST = "0.0.0.0"
PORT = 6002
DB_HOST = "172.31.20.216"
DB_USER = "banco_user"
DB_PASS = "BancoSO2026!"
DB_NAME = "banco_distribuido"
NODO = "SERVIDOR_PYTHON"


def hora():
    return datetime.now().strftime("%H:%M:%S.%f")[:-3]


def conectar_bd():
    return pymysql.connect(
        host=DB_HOST,
        user=DB_USER,
        password=DB_PASS,
        database=DB_NAME,
        autocommit=False,
        charset="utf8mb4",
    )


def registrar_movimiento(cur, cuenta, tipo, monto, saldo_resultante):
    cur.execute(
        "INSERT INTO movimientos (numero_cuenta, tipo, monto, saldo_resultante, nodo_servidor) "
        "VALUES (%s, %s, %s, %s, %s)",
        (cuenta, tipo, monto, saldo_resultante, NODO),
    )


def procesar_mensaje(cadena):
    partes = cadena.strip().split("&")
    cmd = partes[0].upper()

    conn = None
    try:
        conn = conectar_bd()
        with conn.cursor() as cur:
            if cmd == "AUTH":
                if len(partes) < 3:
                    return f"ERROR&Formato AUTH invalido&{NODO}"
                cur.execute(
                    "SELECT c.numero_cuenta, u.nombre_completo "
                    "FROM usuarios u JOIN cuentas c ON u.id = c.usuario_id "
                    "WHERE u.username = %s AND u.password = %s",
                    (partes[1], partes[2]),
                )
                fila = cur.fetchone()
                if fila:
                    conn.commit()
                    return f"OK&AUTH&{fila[0]}&{fila[1]}&{NODO}"
                conn.rollback()
                return f"ERROR&Credenciales invalidas&{NODO}"

            elif cmd == "CONSULTA":
                if len(partes) < 2:
                    return f"ERROR&Formato CONSULTA invalido&{NODO}"
                cuenta = partes[1]
                cur.execute("SELECT saldo FROM cuentas WHERE numero_cuenta = %s", (cuenta,))
                fila = cur.fetchone()
                if not fila:
                    conn.rollback()
                    return f"ERROR&Cuenta no encontrada&{NODO}"
                saldo = Decimal(fila[0])
                registrar_movimiento(cur, cuenta, "CONSULTA", Decimal("0.00"), saldo)
                conn.commit()
                return f"OK&CONSULTA&{saldo:.2f}&{NODO}"

            elif cmd == "CONSIGNAR":
                if len(partes) < 3:
                    return f"ERROR&Formato CONSIGNAR invalido&{NODO}"
                cuenta = partes[1]
                try:
                    monto = Decimal(partes[2])
                except InvalidOperation:
                    return f"ERROR&Monto invalido&{NODO}"
                if monto <= 0:
                    return f"ERROR&El monto debe ser positivo&{NODO}"

                # Bloqueo pesimista (FOR UPDATE) para consistencia ACID entre nodos
                cur.execute(
                    "SELECT saldo FROM cuentas WHERE numero_cuenta = %s FOR UPDATE",
                    (cuenta,),
                )
                fila = cur.fetchone()
                if not fila:
                    conn.rollback()
                    return f"ERROR&Cuenta no encontrada&{NODO}"

                nuevo_saldo = Decimal(fila[0]) + monto
                cur.execute(
                    "UPDATE cuentas SET saldo = %s WHERE numero_cuenta = %s",
                    (nuevo_saldo, cuenta),
                )
                registrar_movimiento(cur, cuenta, "CONSIGNACION", monto, nuevo_saldo)
                conn.commit()
                return f"OK&CONSIGNAR&{nuevo_saldo:.2f}&{NODO}"

            elif cmd == "RETIRAR":
                if len(partes) < 3:
                    return f"ERROR&Formato RETIRAR invalido&{NODO}"
                cuenta = partes[1]
                try:
                    monto = Decimal(partes[2])
                except InvalidOperation:
                    return f"ERROR&Monto invalido&{NODO}"
                if monto <= 0:
                    return f"ERROR&El monto debe ser positivo&{NODO}"

                # Bloqueo pesimista (FOR UPDATE) evita doble gasto concurrente
                cur.execute(
                    "SELECT saldo FROM cuentas WHERE numero_cuenta = %s FOR UPDATE",
                    (cuenta,),
                )
                fila = cur.fetchone()
                if not fila:
                    conn.rollback()
                    return f"ERROR&Cuenta no encontrada&{NODO}"

                saldo_actual = Decimal(fila[0])
                if saldo_actual < monto:
                    conn.rollback()
                    return f"ERROR&Saldo insuficiente (disponible: {saldo_actual:.2f})&{NODO}"

                nuevo_saldo = saldo_actual - monto
                cur.execute(
                    "UPDATE cuentas SET saldo = %s WHERE numero_cuenta = %s",
                    (nuevo_saldo, cuenta),
                )
                registrar_movimiento(cur, cuenta, "RETIRO", monto, nuevo_saldo)
                conn.commit()
                return f"OK&RETIRAR&{nuevo_saldo:.2f}&{NODO}"

            else:
                return f"ERROR&La operacion no existe&{NODO}"

    except Exception as e:
        if conn:
            conn.rollback()
        return f"ERROR&Error de base de datos: {e}&{NODO}"
    finally:
        if conn:
            conn.close()


def manejar_cliente(conn, addr):
    hilo = threading.current_thread().name
    try:
        with conn:
            archivo = conn.makefile("r", encoding="utf-8")
            peticion = archivo.readline().strip()
            if not peticion:
                return
            print(f"[{hora()}] [{hilo}] Recibido: {peticion}", flush=True)
            respuesta = procesar_mensaje(peticion)
            conn.sendall((respuesta + "\n").encode("utf-8"))
            print(f"[{hora()}] [{hilo}] Enviado : {respuesta}", flush=True)
    except Exception as e:
        print(f"[{hora()}] [{hilo}] Error con {addr}: {e}", flush=True)


def main():
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as srv:
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind((HOST, PORT))
        srv.listen(50)
        print(f"[{hora()}] {NODO} escuchando en {HOST}:{PORT}...", flush=True)

        while True:
            conn, addr = srv.accept()
            t = threading.Thread(target=manejar_cliente, args=(conn, addr), daemon=True)
            t.start()


if __name__ == "__main__":
    main()