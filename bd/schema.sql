CREATE DATABASE IF NOT EXISTS banco_distribuido;
USE banco_distribuido;

-- Motor InnoDB obligatorio para soportar transacciones ACID y bloqueos por fila (FOR UPDATE)
CREATE TABLE IF NOT EXISTS usuarios (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(100) NOT NULL,
    nombre_completo VARCHAR(100) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS cuentas (
    numero_cuenta VARCHAR(20) PRIMARY KEY,
    usuario_id INT NOT NULL,
    saldo DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    CONSTRAINT fk_cuenta_usuario FOREIGN KEY (usuario_id) REFERENCES usuarios(id)
) ENGINE=InnoDB;

-- Tabla de auditoria: evidencia que nodo (JAVA o PYTHON) proceso cada transaccion
CREATE TABLE IF NOT EXISTS movimientos (
    id INT AUTO_INCREMENT PRIMARY KEY,
    numero_cuenta VARCHAR(20) NOT NULL,
    tipo ENUM('CONSULTA', 'CONSIGNACION', 'RETIRO') NOT NULL,
    monto DECIMAL(15,2) NOT NULL DEFAULT 0.00,
    saldo_resultante DECIMAL(15,2) NOT NULL,
    nodo_servidor VARCHAR(30) NOT NULL,
    fecha TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_mov_cuenta FOREIGN KEY (numero_cuenta) REFERENCES cuentas(numero_cuenta)
) ENGINE=InnoDB;

-- Usuarios y cuentas de prueba
INSERT IGNORE INTO usuarios (id, username, password, nombre_completo) VALUES
(1, 'jhonny', '1234', 'Jhonny Tello'),
(2, 'manuela', '1234', 'Manuela Marquez'),
(3, 'profe', 'admin2026', 'Evaluacion Sistemas Operativos');

INSERT IGNORE INTO cuentas (numero_cuenta, usuario_id, saldo) VALUES
('1001', 1, 1000000.00),
('1002', 2, 500000.00),
('1003', 3, 100000.00);