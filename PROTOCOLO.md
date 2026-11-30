# Protocolo de Comunicación TCP (Cliente - Orquestador - Servidores)

Todas las peticiones y respuestas viajan en texto plano UTF-8 por Sockets TCP, con campos separados por `|` y terminados en salto de línea (`\n`).

## Puertos de la arquitectura
- Orquestador (Python): `5000`
- Servidor App 1 (Java): `6001`
- Servidor App 2 (Python): `6002`
- Base de Datos (MariaDB): `3306`

## Mensajes soportados
1. **Autenticación**
   - Petición: `AUTH|<usuario>|<clave>\n`
   - Respuesta OK: `OK|AUTH|<numero_cuenta>|<nombre_completo>|<nodo>\n`
   - Respuesta Error: `ERROR|Credenciales invalidas|<nodo>\n`

2. **Consulta de saldo**
   - Petición: `CONSULTA|<numero_cuenta>\n`
   - Respuesta OK: `OK|CONSULTA|<saldo>|<nodo>\n`
   - Respuesta Error: `ERROR|Cuenta no encontrada|<nodo>\n`

3. **Consignación**
   - Petición: `CONSIGNAR|<numero_cuenta>|<monto>\n`
   - Respuesta OK: `OK|CONSIGNAR|<nuevo_saldo>|<nodo>\n`
   - Respuesta Error: `ERROR|El monto debe ser positivo|<nodo>\n`

4. **Retiro**
   - Petición: `RETIRAR|<numero_cuenta>|<monto>\n`
   - Respuesta OK: `OK|RETIRAR|<nuevo_saldo>|<nodo>\n`
   - Respuesta Error: `ERROR|Saldo insuficiente|<nodo>\n`