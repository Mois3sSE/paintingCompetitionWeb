package com.concurso.sistema_votacion.domain.crypto;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Service;

import com.concurso.sistema_votacion.ports.out.RegistroECDSAPort;

@Service
public class ModuloConfidencialidadAES {

    private static final String TRANSFORMACION_CTR = "AES/CTR/NoPadding";
    private static final int LONGITUD_IV_CTR = 16; // Bloque AES = 16 bytes (128 bits)
    private static final int LONGITUD_LLAVE_AES_128 = 16; // 16 bytes = 128 bits

    // Firma ECDSA de la obra cifrada
    private final RegistroECDSAPort registroECDSAPort;

    public ModuloConfidencialidadAES(RegistroECDSAPort registroECDSAPort) {
        this.registroECDSAPort = registroECDSAPort;
    }

    public Map<String, Object> procesarObraIntegrante1(String nombrePintor, String tituloObra, byte[] imagenBytes, String nombreImagenOriginal) throws Exception {
        Map<String, Object> logConsola = new HashMap<>();

        System.out.println("GENERACIÓN DE LLAVE AES (ACUERDO DE CLAVES ECDH CON EL SISTEMA)");
        System.out.println("==============================================================");
        System.out.println("Pintor autenticado:   " + nombrePintor);

        // 1. Cargar llaves desde los directorios locales
        String carpetaPintor = nombrePintor.trim().replaceAll("\\s+", "_");
        String rutaPrivPintor = "claves_usuarios/Pintores/" + carpetaPintor + "/" + carpetaPintor + "_priv.pem";
        String rutaPubSistema = "clave_sistema/pub_sist.pem";

        PrivateKey privPintor = cargarLlavePrivadaEC(rutaPrivPintor);
        PublicKey pubSistema = cargarLlavePublicaEC(rutaPubSistema);

        // 2. Acuerdo de claves ECDH
        KeyAgreement keyAgreement = KeyAgreement.getInstance("ECDH");
        keyAgreement.init(privPintor);
        keyAgreement.doPhase(pubSistema, true);
        byte[] secretoCompartido = keyAgreement.generateSecret();

        // 3. Derivación SHA-256 truncada a 128 bits (16 bytes) para AES-128
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        byte[] hashCompleto = sha256.digest(secretoCompartido);
        byte[] aesKeyBytes = Arrays.copyOf(hashCompleto, LONGITUD_LLAVE_AES_128);
        SecretKeySpec aesKey = new SecretKeySpec(aesKeyBytes, "AES");

        System.out.println("==============================================================");
        System.out.println(" LLAVE SIMÉTRICA AES GENERADA EXITOSAMENTE (ECDH)");
        System.out.println("==============================================================");
        System.out.println("Algoritmo derivado:            AES (128 bits)");
        System.out.println("Operación Criptográfica:       d_pintor * Q_sistema -> SHA-256 (128 bits)");
        System.out.println("LLAVE AES (Base64):            " + Base64.getEncoder().encodeToString(aesKeyBytes));

        // 4. Cifrado en modo contador (AES-128-CTR)
        System.out.println("\nCIFRADO DE IMAGEN / OBRA (AES-128-CTR)");
        System.out.println("==============================================================");

        Cipher cipher = Cipher.getInstance(TRANSFORMACION_CTR);
        byte[] iv = new byte[LONGITUD_IV_CTR];
        SecureRandom.getInstanceStrong().nextBytes(iv); // Contador/IV inicial aleatorio de 16 bytes
        IvParameterSpec ivSpec = new IvParameterSpec(iv);

        cipher.init(Cipher.ENCRYPT_MODE, aesKey, ivSpec);
        byte[] payloadCifrado = cipher.doFinal(imagenBytes);

        // 5. Concatenar IV (16 bytes) + Payload Cifrado y guardar en archivo físico
        String nombreArchivoSalida = "imagenes/imagen_Cifrado_" + carpetaPintor + "_" + System.currentTimeMillis() + ".png";
        File dirImagenes = new File("imagenes");
        if (!dirImagenes.exists()) {
            dirImagenes.mkdirs();
        }

        try (FileOutputStream fos = new FileOutputStream(nombreArchivoSalida)) {
            fos.write(iv);
            fos.write(payloadCifrado);
        }

        System.out.println("==============================================================");
        System.out.println(" IMAGEN CIFRADA CON ÉXITO (AES-128-CTR)");
        System.out.println("==============================================================");
        System.out.println("Tamaño imagen original:      " + imagenBytes.length + " bytes");
        System.out.println("IV / Contador (16 bytes):      " + Base64.getEncoder().encodeToString(iv));
        System.out.println("Tamaño de payload cifrado:   " + payloadCifrado.length + " bytes");
        System.out.println("Archivo cifrado exportado:   " + nombreArchivoSalida + " (total: " + (iv.length + payloadCifrado.length) + " bytes)");

        // El pintor firma la obra cifrada (IV + cifrado) con su llave privada (SHA256withECDSA)
        byte[] obraCifrada = Files.readAllBytes(new File(nombreArchivoSalida).toPath());
        String firmaECDSA = Base64.getEncoder().encodeToString(registroECDSAPort.firmarECDSA(obraCifrada, privPintor));
        System.out.println("Firma ECDSA del pintor:      " + firmaECDSA);

        // 6. Registrar en la base de datos SQLite (Tabla OBRAS)
        String urlDb = "jdbc:sqlite:db/votacion.db";
        try (Connection conn = DriverManager.getConnection(urlDb)) {
            int autorId = -1;
            try (PreparedStatement pstmtUser = conn.prepareStatement("SELECT id FROM USUARIOS WHERE nombre_usuario = ?")) {
                pstmtUser.setString(1, nombrePintor);
                ResultSet rs = pstmtUser.executeQuery();
                if (rs.next()) {
                    autorId = rs.getInt("id");
                }
            }

            if (autorId == -1) {
                throw new Exception("No se encontró el ID del usuario pintor en la base de datos.");
            }

            String sqlInsert = "INSERT INTO OBRAS (titulo, autor_id, nombre_archivo_original, ruta_imagen_cifrada, firma_ecdsa_pintor, fecha_registro) VALUES (?, ?, ?, ?, ?, ?)";
            try (PreparedStatement pstmtInsert = conn.prepareStatement(sqlInsert)) {
                pstmtInsert.setString(1, tituloObra);
                pstmtInsert.setInt(2, autorId);
                pstmtInsert.setString(3, nombreImagenOriginal);
                pstmtInsert.setString(4, nombreArchivoSalida);
                pstmtInsert.setString(5, firmaECDSA);
                pstmtInsert.setString(6, LocalDateTime.now().toString());
                pstmtInsert.executeUpdate();
            }
            System.out.println("[DB] Registro de la obra guardado exitosamente en la tabla OBRAS.");
        }

        logConsola.put("mensaje", "Proceso del Integrante 1 completado y registrado en la BD");
        logConsola.put("archivoGenerado", nombreArchivoSalida);
        logConsola.put("firmaECDSA", firmaECDSA);

        // Detalle del proceso para mostrarlo en la página
        logConsola.put("titulo", tituloObra);
        logConsola.put("acuerdoLlaves", "ECDH secp256r1: d_pintor x Q_sistema");
        logConsola.put("derivacionLlave", "SHA-256 del secreto compartido, truncado a 128 bits");
        logConsola.put("algoritmoCifrado", "AES-128-CTR (AES/CTR/NoPadding)");
        logConsola.put("ivBase64", Base64.getEncoder().encodeToString(iv));
        logConsola.put("tamanoOriginal", imagenBytes.length);
        logConsola.put("tamanoCifrado", obraCifrada.length);
        logConsola.put("hashSha256", HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(obraCifrada)));
        logConsola.put("algoritmoFirma", "SHA256withECDSA (curva secp256r1)");
        return logConsola;
    }

    // Descifrado para el juez: d_sistema * Q_pintor = d_pintor * Q_sistema (mismo secreto ECDH -> misma llave AES-128)
    public byte[] descifrarObra(byte[] obraCifrada, String llavePublicaPintorB64) throws Exception {
        if (obraCifrada == null || obraCifrada.length <= LONGITUD_IV_CTR) {
            throw new IllegalArgumentException("El archivo cifrado es inválido o está incompleto.");
        }

        PrivateKey privSistema = cargarLlavePrivadaEC("clave_sistema/priv_sist.pem");
        PublicKey pubPintor = KeyFactory.getInstance("EC")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(llavePublicaPintorB64)));

        KeyAgreement keyAgreement = KeyAgreement.getInstance("ECDH");
        keyAgreement.init(privSistema);
        keyAgreement.doPhase(pubPintor, true);

        byte[] hashCompleto = MessageDigest.getInstance("SHA-256").digest(keyAgreement.generateSecret());
        byte[] aesKeyBytes = Arrays.copyOf(hashCompleto, LONGITUD_LLAVE_AES_128);
        SecretKeySpec aesKey = new SecretKeySpec(aesKeyBytes, "AES");

        // Los primeros 16 bytes son el IV/contador; el resto es el texto cifrado
        Cipher cipher = Cipher.getInstance(TRANSFORMACION_CTR);
        cipher.init(Cipher.DECRYPT_MODE, aesKey, new IvParameterSpec(obraCifrada, 0, LONGITUD_IV_CTR));
        return cipher.doFinal(obraCifrada, LONGITUD_IV_CTR, obraCifrada.length - LONGITUD_IV_CTR);
    }

    private PrivateKey cargarLlavePrivadaEC(String path) throws Exception {
        String keyContent = new String(Files.readAllBytes(new File(path).toPath()));
        keyContent = keyContent.replaceAll("-----BEGIN PRIVATE KEY-----", "")
                               .replaceAll("-----END PRIVATE KEY-----", "")
                               .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(keyContent);
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
    }

    private PublicKey cargarLlavePublicaEC(String path) throws Exception {
        String keyContent = new String(Files.readAllBytes(new File(path).toPath()));
        keyContent = keyContent.replaceAll("-----BEGIN PUBLIC KEY-----", "")
                               .replaceAll("-----END PUBLIC KEY-----", "")
                               .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(keyContent);
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(keyBytes));
    }
}
