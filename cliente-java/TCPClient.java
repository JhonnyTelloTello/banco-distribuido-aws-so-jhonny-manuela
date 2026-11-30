import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;

public class TCPClient {
    private static final int SERVER_PORT = 5000; // Puerto del Orquestador
    private static String orquestadorIP;

    public static void main(String args[]) {
        Scanner sc = new Scanner(System.in);

        if (args.length > 0) {
            orquestadorIP = args[0].trim();
        } else {
            System.out.print("Ingresa la IP Publica del EC2-ORQUESTADOR: ");
            orquestadorIP = sc.nextLine().trim();
        }

        System.out.println("\n=== SISTEMA BANCARIO DISTRIBUIDO AWS (UNAL) ===");
        System.out.println("Conectado unicamente al Orquestador: " + orquestadorIP + ":" + SERVER_PORT);

        while (true) {
            System.out.println("\n--- INICIO DE SESION ---");
            System.out.print("Usuario (o escribe 'salir'): ");
            String user = sc.nextLine().trim();
            if (user.equalsIgnoreCase("salir")) break;

            System.out.print("Clave: ");
            String pass = sc.nextLine().trim();

            String resp = enviarMensaje("AUTH&" + user + "&" + pass);
            String[] p = resp.split("&");

            if (!p[0].equals("OK")) {
                System.out.println(">> " + resp);
                continue;
            }

            String cuenta = p[2];
            String nombre = p[3];
            String nodo = p.length > 4 ? p[4] : "DESCONOCIDO";
            System.out.println("\nBienvenido/a, " + nombre + " | Cuenta: " + cuenta + " (Atendido por: " + nodo + ")");

            menuOperaciones(sc, cuenta);
        }

        System.out.println("Cliente cerrado.");
        sc.close();
    }

    private static void menuOperaciones(Scanner sc, String cuenta) {
        while (true) {
            System.out.println("\n--- MENU CUENTA " + cuenta + " ---");
            System.out.println("1. Consultar saldo");
            System.out.println("2. Consignar dinero");
            System.out.println("3. Retirar dinero");
            System.out.println("4. Prueba de concurrencia (varios retiros al mismo tiempo)");
            System.out.println("5. Cerrar sesion");
            System.out.print("Elige una opcion: ");
            String op = sc.nextLine().trim();

            if (op.equals("1")) {
                mostrarResultado(enviarMensaje("CONSULTA&" + cuenta));
            } else if (op.equals("2")) {
                System.out.print("Monto a consignar: ");
                String monto = sc.nextLine().trim();
                mostrarResultado(enviarMensaje("CONSIGNAR&" + cuenta + "&" + monto));
            } else if (op.equals("3")) {
                System.out.print("Monto a retirar: ");
                String monto = sc.nextLine().trim();
                mostrarResultado(enviarMensaje("RETIRAR&" + cuenta + "&" + monto));
            } else if (op.equals("4")) {
                pruebaConcurrencia(sc, cuenta);
            } else if (op.equals("5")) {
                return;
            } else {
                System.out.println("Opcion invalida.");
            }
        }
    }

    private static void pruebaConcurrencia(Scanner sc, String cuenta) {
        try {
            System.out.print("Cuantos hilos simultaneos quieres lanzar (ej. 10): ");
            int hilos = Integer.parseInt(sc.nextLine().trim());
            System.out.print("Monto a retirar por cada hilo (ej. 20000): ");
            String monto = sc.nextLine().trim();

            System.out.println("\nLanzando " + hilos + " retiros simultaneos de $" + monto + "...");
            CountDownLatch salida = new CountDownLatch(1);
            CountDownLatch terminados = new CountDownLatch(hilos);

            for (int i = 1; i <= hilos; i++) {
                final int id = i;
                new Thread(() -> {
                    try {
                        salida.await();
                        String resp = enviarMensaje("RETIRAR&" + cuenta + "&" + monto);
                        System.out.println("[Hilo #" + id + "] -> " + resp);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        terminados.countDown();
                    }
                }).start();
            }

            salida.countDown();
            terminados.await();

            System.out.println("\nPrueba terminada. Saldo final real en BD:");
            mostrarResultado(enviarMensaje("CONSULTA&" + cuenta));
        } catch (Exception e) {
            System.out.println("Error en prueba: " + e.getMessage());
        }
    }

    private static String enviarMensaje(String mensaje) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(orquestadorIP, SERVER_PORT), 5000);
            s.setSoTimeout(8000);

            PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));

            out.println(mensaje);
            String data = in.readLine();
            return (data != null) ? data : "ERROR&Sin respuesta del orquestador";
        } catch (IOException e) {
            return "ERROR&No se pudo conectar al Orquestador (" + e.getMessage() + ")";
        }
    }

    private static void mostrarResultado(String resp) {
        String[] p = resp.split("&");
        if (p[0].equals("OK") && p.length >= 4) {
            System.out.println(">> EXITO [" + p[1] + "] | Saldo actual: $" + p[2] + " | Nodo: " + p[3]);
        } else {
            System.out.println(">> " + resp);
        }
    }
}