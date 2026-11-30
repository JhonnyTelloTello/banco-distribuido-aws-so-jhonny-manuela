# Protocolo de Comunicación TCP (Cliente - Orquestador - Servidores)

Mensajes en texto plano UTF-8 por Sockets TCP, campos separados por `&` (siguiendo la plantilla base `TCPServer.java` del curso) y terminados en salto de línea (`\n`).

## Puertos y Nodos en AWS
- Orquestador (Python): `172.31.27.252:5000`
- Servidor App 1 (Java): `172.31.20.229:6001`
- Servidor App 2 (Python): `172.31.18.138:6002`
- Base de Datos (MariaDB): `172.31.20.216:3306`

## Comandos
1. Autenticación:
   - Petición: `AUTH&<usuario>&<clave>\n`
   - OK: `OK&AUTH&<cuenta>&<nombre>&<nodo>\n`
   - Error: `ERROR&Credenciales invalidas&<nodo>\n`
2. Consulta de saldo:
   - Petición: `CONSULTA&<cuenta>\n`
   - OK: `OK&CONSULTA&<saldo>&<nodo>\n`
3. Consignación:
   - Petición: `CONSIGNAR&<cuenta>&<monto>\n`
   - OK: `OK&CONSIGNAR&<nuevo_saldo>&<nodo>\n`
4. Retiro:
   - Petición: `RETIRAR&<cuenta>&<monto>\n`
   - OK: `OK&RETIRAR&<nuevo_saldo>&<nodo>\n`