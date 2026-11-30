import java.io.*;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class TCPServer {
    public static final int SERVER_PORT = 6001;
    public static final String DB_URL = "jdbc:mariadb://172.31.20.216:3306/banco_distribuido";
    public static final String DB_USER = "banco_user";
    public static final String DB_PASS = "BancoSO2026!";
    public static final String NODO = "SERVIDOR_JAVA";

    public static void main(String args[]) {
        try {
            ServerSocket listenSocket = new ServerSocket(SERVER_PORT);
            System.out.println("[" + hora() + "] " + NODO + " escuchando en el puerto " + SERVER_PORT + "...");
            while (true) {
                Socket clientSocket = listenSocket.accept();
                new Connection(clientSocket);
            }
        } catch (IOException e) {
            System.out.println("Listen socket: " + e.getMessage());
        }
    }

    public static String hora() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"));
    }
}

class Connection extends Thread {
    BufferedReader in;
    PrintWriter out;
    Socket clientSocket;

    public Connection(Socket aClientSocket) {
        try {
            clientSocket = aClientSocket;
            in = new BufferedReader(new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(clientSocket.getOutputStream(), StandardCharsets.UTF_8), true);
            this.start();
        } catch (IOException e) {
            System.out.println("Connection: " + e.getMessage());
        }
    }

    public String procesarMensaje(String cadena) {
        System.out.println("[" + TCPServer.hora() + "] [" + this.getName() + "] Recibido: " + cadena);
        String[] arreglo = cadena.trim().split("&");
        String protocolo = arreglo[0].toUpperCase();

        try (java.sql.Connection conn = DriverManager.getConnection(
                TCPServer.DB_URL, TCPServer.DB_USER, TCPServer.DB_PASS)) {

            // Transacciones manuales para garantizar propiedades ACID
            conn.setAutoCommit(false);

            if (protocolo.equals("AUTH")) {
                if (arreglo.length < 3) return "ERROR&Formato AUTH invalido&" + TCPServer.NODO;
                return autenticar(conn, arreglo[1], arreglo[2]);
            } else if (protocolo.equals("CONSULTA")) {
                if (arreglo.length < 2) return "ERROR&Formato CONSULTA invalido&" + TCPServer.NODO;
                return consultarSaldo(conn, arreglo[1]);
            } else if (protocolo.equals("CONSIGNAR")) {
                if (arreglo.length < 3) return "ERROR&Formato CONSIGNAR invalido&" + TCPServer.NODO;
                return consignar(conn, arreglo[1], arreglo[2]);
            } else if (protocolo.equals("RETIRAR")) {
                if (arreglo.length < 3) return "ERROR&Formato RETIRAR invalido&" + TCPServer.NODO;
                return retirar(conn, arreglo[1], arreglo[2]);
            } else {
                return "ERROR&La operacion no existe&" + TCPServer.NODO;
            }
        } catch (SQLException e) {
            return "ERROR&Error de base de datos: " + e.getMessage() + "&" + TCPServer.NODO;
        }
    }

    private String autenticar(java.sql.Connection conn, String user, String pass) throws SQLException {
        String sql = "SELECT c.numero_cuenta, u.nombre_completo " +
                     "FROM usuarios u JOIN cuentas c ON u.id = c.usuario_id " +
                     "WHERE u.username = ? AND u.password = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, user);
            ps.setString(2, pass);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String cuenta = rs.getString("numero_cuenta");
                    String nombre = rs.getString("nombre_completo");
                    conn.commit();
                    return "OK&AUTH&" + cuenta + "&" + nombre + "&" + TCPServer.NODO;
                }
            }
        }
        conn.rollback();
        return "ERROR&Credenciales invalidas&" + TCPServer.NODO;
    }

    private String consultarSaldo(java.sql.Connection conn, String cuenta) throws SQLException {
        String sql = "SELECT saldo FROM cuentas WHERE numero_cuenta = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cuenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal saldo = rs.getBigDecimal("saldo");
                    registrarMovimiento(conn, cuenta, "CONSULTA", BigDecimal.ZERO, saldo);
                    conn.commit();
                    return "OK&CONSULTA&" + fmt(saldo) + "&" + TCPServer.NODO;
                }
            }
        }
        conn.rollback();
        return "ERROR&Cuenta no encontrada&" + TCPServer.NODO;
    }

    private String consignar(java.sql.Connection conn, String cuenta, String montoStr) throws SQLException {
        BigDecimal monto;
        try {
            monto = new BigDecimal(montoStr);
        } catch (NumberFormatException e) {
            return "ERROR&Monto invalido&" + TCPServer.NODO;
        }
        if (monto.compareTo(BigDecimal.ZERO) <= 0) {
            return "ERROR&El monto debe ser positivo&" + TCPServer.NODO;
        }

        // Bloqueo pesimista (FOR UPDATE) evita condiciones de carrera entre nodos
        String sqlSel = "SELECT saldo FROM cuentas WHERE numero_cuenta = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sqlSel)) {
            ps.setString(1, cuenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    conn.rollback();
                    return "ERROR&Cuenta no encontrada&" + TCPServer.NODO;
                }
                BigDecimal nuevoSaldo = rs.getBigDecimal("saldo").add(monto);
                try (PreparedStatement psUpd = conn.prepareStatement(
                        "UPDATE cuentas SET saldo = ? WHERE numero_cuenta = ?")) {
                    psUpd.setBigDecimal(1, nuevoSaldo);
                    psUpd.setString(2, cuenta);
                    psUpd.executeUpdate();
                }
                registrarMovimiento(conn, cuenta, "CONSIGNACION", monto, nuevoSaldo);
                conn.commit();
                return "OK&CONSIGNAR&" + fmt(nuevoSaldo) + "&" + TCPServer.NODO;
            }
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        }
    }

    private String retirar(java.sql.Connection conn, String cuenta, String montoStr) throws SQLException {
        BigDecimal monto;
        try {
            monto = new BigDecimal(montoStr);
        } catch (NumberFormatException e) {
            return "ERROR&Monto invalido&" + TCPServer.NODO;
        }
        if (monto.compareTo(BigDecimal.ZERO) <= 0) {
            return "ERROR&El monto debe ser positivo&" + TCPServer.NODO;
        }

        // Bloqueo pesimista (FOR UPDATE) evita doble gasto concurrente
        String sqlSel = "SELECT saldo FROM cuentas WHERE numero_cuenta = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sqlSel)) {
            ps.setString(1, cuenta);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    conn.rollback();
                    return "ERROR&Cuenta no encontrada&" + TCPServer.NODO;
                }
                BigDecimal saldoActual = rs.getBigDecimal("saldo");
                if (saldoActual.compareTo(monto) < 0) {
                    conn.rollback();
                    return "ERROR&Saldo insuficiente (disponible: " + fmt(saldoActual) + ")&" + TCPServer.NODO;
                }
                BigDecimal nuevoSaldo = saldoActual.subtract(monto);
                try (PreparedStatement psUpd = conn.prepareStatement(
                        "UPDATE cuentas SET saldo = ? WHERE numero_cuenta = ?")) {
                    psUpd.setBigDecimal(1, nuevoSaldo);
                    psUpd.setString(2, cuenta);
                    psUpd.executeUpdate();
                }
                registrarMovimiento(conn, cuenta, "RETIRO", monto, nuevoSaldo);
                conn.commit();
                return "OK&RETIRAR&" + fmt(nuevoSaldo) + "&" + TCPServer.NODO;
            }
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        }
    }

    private void registrarMovimiento(java.sql.Connection conn, String cuenta, String tipo,
                                     BigDecimal monto, BigDecimal saldoRes) throws SQLException {
        String sql = "INSERT INTO movimientos (numero_cuenta, tipo, monto, saldo_resultante, nodo_servidor) " +
                     "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cuenta);
            ps.setString(2, tipo);
            ps.setBigDecimal(3, monto);
            ps.setBigDecimal(4, saldoRes);
            ps.setString(5, TCPServer.NODO);
            ps.executeUpdate();
        }
    }

    private String fmt(BigDecimal val) {
        return String.format(Locale.US, "%.2f", val);
    }

    @Override
    public void run() {
        try {
            String data = in.readLine();
            if (data != null && !data.trim().isEmpty()) {
                String respuesta = procesarMensaje(data);
                System.out.println("[" + TCPServer.hora() + "] [" + this.getName() + "] Enviado : " + respuesta);
                out.println(respuesta);
            }
        } catch (IOException e) {
            System.out.println("readline: " + e.getMessage());
        } finally {
            try {
                clientSocket.close();
            } catch (IOException e) {
                // cierre ignorado
            }
        }
    }
}