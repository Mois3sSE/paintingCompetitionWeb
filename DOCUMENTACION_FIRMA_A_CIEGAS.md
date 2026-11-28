# Documentación Técnica: Módulo de Firma a Ciegas de Chaum (RSA) y Arquitectura con Spring Boot

Este documento explica en detalle cada clase, interfaz, método y anotación desarrollada para el flujo de **Firma a Ciegas de David Chaum (RSA)** y la gestión de llaves del **Presidente**, así como las razones arquitectónicas por las cuales **Spring Boot** es la opción más recomendable para esta etapa del proyecto.

---

## 1. ¿Por qué usar Spring Boot es lo más recomendable ahora?

En la primera etapa del proyecto, el sistema funcionaba por consola (`Scanner` y archivos sueltos en carpetas). Al pasar a una aplicación Web con base de datos relacional (**SQLite**), **Spring Boot** es la mejor herramienta por 5 razones clave:

1. **Respeto natural por la Arquitectura Hexagonal (Inyección de Dependencias):**
   En la Arquitectura Hexagonal, las clases de negocio no deben hacer `new SqliteLlavesRSARepository()` directamente, sino depender de interfaces (`Ports`). El contenedor de **Inversión de Control (IoC)** de Spring Boot conecta automáticamente las interfaces (`ports/in`, `ports/out`) con sus implementaciones (`domain/service`, `adapters/out/sqlite`) sin acoplar el código.
2. **Servidor Web Embebido (Apache Tomcat):**
   No necesitas instalar ni configurar servidores externos (como XAMPP, GlassFish o Tomcat manual). Spring Boot incluye el servidor web embebido que sirve tus archivos HTML (`index.html`, `logIn.html`, `firma_a_ciegas.html`) y escucha peticiones en el puerto `8082` inmediatamente.
3. **Exposición rápida de APIs REST (`@RestController`):**
   Permite que el navegador (mediante `fetch()` en JavaScript) se comunique con tus módulos criptográficos en Java enviando y recibiendo datos en formato **JSON** de forma nativa.
4. **Integración limpia con Bouncy Castle y JCA:**
   Al seguir siendo Java en el backend, puedes reutilizar **exactamente el mismo motor criptográfico** (`ModuloAnonimatoRSA`, `ModuloRegistroECDSA`) que se diseñó en la fase de consola sin tener que reescribir las matemáticas de curvas elípticas o RSA desde cero.
5. **Gestión centralizada de configuración (`application.properties`):**
   Permite definir en un solo lugar la ruta de la base de datos (`jdbc:sqlite:db/votacion.db`) y el puerto del servidor, e inyectarlo en cualquier adaptador que lo necesite.

---

## 2. Explicación de las Anotaciones de Spring Boot utilizadas

A lo largo de las clases verás anotaciones que empiezan con `@`. Aquí está qué hace cada una:

| Anotación | ¿Dónde se usa? | ¿Para qué sirve? |
| :--- | :--- | :--- |
| `@SpringBootApplication` | [`SistemaVotacionApplication`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/SistemaVotacionApplication.java) | Marca la clase principal que arranca el proyecto. Activa la autoconfiguración de Spring y escanea todas las subcarpetas (`domain`, `ports`, `adapters`) buscando componentes. |
| `@Component` | [`ModuloAnonimatoRSA`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/domain/crypto/ModuloAnonimatoRSA.java) | Le indica a Spring que esta clase criptográfica debe ser administrada como un *Bean* (una instancia única reutilizable) para poder inyectarla donde se necesite. |
| `@Service` | [`LlavesPresidenteService`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/domain/service/LlavesPresidenteService.java) | Especialización de `@Component` para la capa de **Dominio / Lógica de Negocio**. Indica que esa clase coordina un caso de uso del sistema. |
| `@Repository` | [`SqliteLlavesRSARepository`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/out/sqlite/SqliteLlavesRSARepository.java) | Especialización de `@Component` para los **Adaptadores de Salida de Base de Datos**. Indica que esta clase ejecuta consultas SQL sobre SQLite. |
| `@RestController` | [`AuthController`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/in/web/AuthController.java) | Convierte la clase en un **Adaptador de Entrada Web** capaz de recibir peticiones HTTP desde los archivos HTML y responder automáticamente en formato JSON. |
| `@RequestMapping("/api")` | [`AuthController`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/in/web/AuthController.java) | Define el prefijo base de la URL para todos los endpoints de ese controlador (por ejemplo, `/api/login`, `/api/registro`). |
| `@PostMapping("/login")` | [`AuthController`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/in/web/AuthController.java) | Indica que el método responde a peticiones HTTP de tipo `POST` (usadas para enviar datos sensibles como contraseñas o firmas). |
| `@RequestBody` | [`AuthController`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/in/web/AuthController.java) | Toma el cuerpo JSON enviado por el `fetch()` de JavaScript y lo transforma automáticamente en un `Map<String, String>` de Java. |
| `@Value("${...}")` | [`SqliteLlavesRSARepository`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/out/sqlite/SqliteLlavesRSARepository.java) | Lee un valor directamente desde el archivo `application.properties` (en nuestro caso, la URL `jdbc:sqlite:db/votacion.db`) y lo guarda en una variable. |

---

## 3. Análisis Detallado de cada Clase Desarrollada para Firma a Ciegas (RSA)

El flujo de firma a ciegas y llaves del Presidente está dividido en **6 archivos Java** (siguiendo la Arquitectura Hexagonal) y **1 vista HTML**. A continuación se detalla cada uno:

---

### 3.1. [`MotorCriptograficoPort.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/ports/out/MotorCriptograficoPort.java) (Puerto Base)
* **Ubicación:** `ports/out/MotorCriptograficoPort.java`
* **¿Por qué existe?** Es el contrato raíz de todos los módulos criptográficos del sistema. Define las tres primitivas generales del concurso: `cifrar`, `firmar` y `cegar`.
* **Métodos:**
  * `byte[] cifrar(byte[] datos, Object clave)`: Contrato general para cifrado.
  * `byte[] firmar(byte[] datos, Object clavePrivada)`: Contrato general para firma digital.
  * `byte[] cegar(byte[] datos, Object clavePublica)`: Contrato general para ocultar un voto antes de enviarlo al Presidente.

---

### 3.2. [`AnonimatoRSAPort.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/ports/out/AnonimatoRSAPort.java) (Puerto de Salida RSA)
* **Ubicación:** `ports/out/AnonimatoRSAPort.java`
* **¿Por qué existe?** En la Arquitectura Hexagonal, los servicios de dominio (como `LlavesPresidenteService`) **no deben depender directamente de la clase concreta `ModuloAnonimatoRSA`**, sino de una interfaz. Si mañana cambias la librería Bouncy Castle por otra, el resto del sistema no se entera porque sigue llamando a los métodos de esta interfaz.
* **Métodos declarados:**
  * `generarParLlavesRSA()`
  * `generarFactorCegado(...)`
  * `cegarMensaje(...)`
  * `firmarCegadoRSA(...)`
  * `descegarFirmaRSA(...)`
  * `verificarFirmaRSA(...)`
  * `guardarLlavePublica(...)`, `guardarLlavePrivada(...)`, `guardarParLlavesRSA(...)`
  * `cargarLlavePublica(...)`, `cargarLlavePrivada(...)`

---

### 3.3. [`ModuloAnonimatoRSA.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/domain/crypto/ModuloAnonimatoRSA.java) (Motor Criptográfico de Chaum)
* **Ubicación:** `domain/crypto/ModuloAnonimatoRSA.java`
* **¿Por qué existe?** Es la clase central que implementa toda la matemática del protocolo de **Firma a Ciegas de David Chaum** utilizando **RSA de 3072 bits** y los motores de bajo nivel de **Bouncy Castle** (`RSABlindingEngine`, `RSABlindingFactorGenerator`, `RSAEngine`).

#### Explicación de cada método y qué ocurre por dentro:

1. **`generarParLlavesRSA()`**:
   * **¿Para qué sirve?** Crea el par de llaves RSA (pública y privada) del Presidente.
   * **¿Qué hace por dentro?** Usa `KeyPairGenerator.getInstance("RSA")`, lo inicializa con un tamaño de módulo de **3072 bits** (`generador.initialize(3072)`) cumpliendo con el estándar de seguridad FIPS 186-5, y retorna el objeto `KeyPair`.

2. **`generarFactorCegado(RSAPublicKey clavePublicaRSA)`**:
   * **¿Para qué sirve?** Genera el número aleatorio secreto $r$ (llamado *factor de cegado*) que el Juez usa para enmascarar su voto.
   * **¿Qué hace por dentro?**
     1. Extrae el módulo ($N$) y el exponente público ($e$) de la llave pública del Presidente y los envuelve en un objeto `RSAKeyParameters` de Bouncy Castle.
     2. Instancia `RSABlindingFactorGenerator` junto con un generador aleatorio seguro (`SecureRandom`).
     3. Calcula y devuelve un `BigInteger` $r$ tal que $r$ sea coprimo con $N$ ($\gcd(r, N) = 1$).

3. **`cegarMensaje(byte[] mensaje, BigInteger factorCegado, RSAPublicKey clavePublicaRSA)`**:
   * **¿Para qué sirve?** Oculta matemáticamente el voto en claro ($m$) del Juez usando el factor $r$ y la llave pública del Presidente:
     $$m' = m \cdot r^e \pmod N$$
   * **¿Qué hace por dentro?**
     1. Construye los parámetros `RSABlindingParameters` combinando la llave pública del Presidente y el `factorCegado` ($r$).
     2. Inicializa `RSABlindingEngine` en modo **cegado** (`motorCegado.init(true, parametrosCegado)`).
     3. Procesa el bloque de bytes del voto (`processBlock`) y devuelve los bytes cegados $m'$, que son completamente ininteligibles para el Presidente.

4. **`firmarCegadoRSA(byte[] mensajeCegado, RSAPrivateKey clavePrivadaRSA)`**:
   * **¿Para qué sirve?** Es la acción que ejecuta el **Presidente**. Firma los bytes cegados $m'$ con su llave privada ($d$) sin saber qué calificación contiene:
     $$s' = (m')^d \pmod N$$
   * **¿Qué hace por dentro?**
     1. Extrae el módulo ($N$) y el exponente privado ($d$) de la llave privada RSA del Presidente (`RSAKeyParameters(true, ...)`).
     2. Inicializa el motor matemático `RSAEngine` en modo de operación privada (`motorRSA.init(true, llavePrivadaBC)`).
     3. Ejecuta la exponenciación modular sobre `mensajeCegado` y devuelve la **firma ciega** $s'$.

5. **`descegarFirmaRSA(byte[] firmaCegada, BigInteger factorCegado, RSAPublicKey clavePublicaRSA)`**:
   * **¿Para qué sirve?** Cuando el Presidente devuelve la firma ciega $s'$, el Juez le quita la máscara multiplicando por el inverso modular $r^{-1} \pmod N$:
     $$s = s' \cdot r^{-1} \equiv m^d \pmod N$$
   * **¿Qué hace por dentro?**
     1. Configura `RSABlindingParameters` con la llave pública del Presidente y el mismo `factorCegado` ($r$) que usó al inicio.
     2. Inicializa `RSABlindingEngine` con `false` (`motorCegado.init(false, parametrosCegado)`), lo que le indica al motor que debe **invertir/descegar** en lugar de cegar.
     3. Devuelve la firma RSA pura $s$ sobre el voto original del Juez.

6. **`verificarFirmaRSA(byte[] mensajeOriginal, byte[] firmaDescegada, RSAPublicKey clavePublicaRSA)`**:
   * **¿Para qué sirve?** Permite comprobar matemáticamente en la etapa de resultados que la firma $s$ fue emitida por el Presidente sobre el voto $m$:
     $$s^e \equiv m \pmod N$$
   * **¿Qué hace por dentro?**
     1. Inicializa `RSAEngine` con la llave pública del Presidente (`e`, `N`).
     2. Aplica la operación inversa sobre `firmaDescegada` para recuperar el mensaje original (`mensajeRecuperado`).
     3. Usa el método auxiliar `limpiarCeros(...)` (que quita los ceros de relleno a la izquierda que agrega el bloque matemático de `BigInteger`) y compara con `Arrays.equals(...)` si el mensaje recuperado de la firma es idéntico byte por byte al `mensajeOriginal`. Si alguien alteró la calificación, retorna `false`.

7. **`guardarLlavePublica(...)` y `guardarLlavePrivada(...)`**:
   * **¿Para qué sirven?** Guardan las llaves RSA en disco en texto codificado en Base64.
   * **¿Qué hacen por dentro?** Verifican que la carpeta padre exista (`Files.createDirectories`), toman los bytes codificados de la llave (`getEncoded()`, que usa formato estándar **X.509** para públicas y **PKCS#8** para privadas), los convierten a texto **Base64** y los escriben en el archivo indicado.

8. **`cargarLlavePublica(...)` y `cargarLlavePrivada(...)`**:
   * **¿Para qué sirven?** Leen un archivo `.pem` o `.txt` del disco y reconstruyen el objeto `RSAPublicKey` o `RSAPrivateKey` de Java.
   * **¿Qué hacen por dentro?** Leen el texto Base64 del archivo, lo decodifican a `byte[]`, y mediante `KeyFactory.getInstance("RSA")` junto con `X509EncodedKeySpec` (para pública) o `PKCS8EncodedKeySpec` (para privada) reconstruyen la llave lista para usarse en operaciones matemáticas.

---

### 3.4. [`LlavesRSARepositoryPort.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/ports/out/LlavesRSARepositoryPort.java) y [`SqliteLlavesRSARepository.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/out/sqlite/SqliteLlavesRSARepository.java)
* **Ubicación:**
  * Puerto: `ports/out/LlavesRSARepositoryPort.java`
  * Adaptador: `adapters/out/sqlite/SqliteLlavesRSARepository.java`
* **¿Por qué existen?** Separan las consultas SQL de la lógica de negocio. El servicio del Presidente solo pide *"¿ya existe llave en la BD?"* o *"guarda esta llave pública"*, y `SqliteLlavesRSARepository` se encarga de hablar con `db/votacion.db`.
* **Métodos y qué hacen por dentro:**
  1. **`existeLlavePublicaPorUsuario(int usuarioId)`**:
     * Abre una conexión JDBC a SQLite (`DriverManager.getConnection(dbUrl)`).
     * Ejecuta `SELECT 1 FROM LLAVES_RSA WHERE usuario_id = ?`.
     * Retorna `true` si el Presidente ya tiene su llave pública registrada en la tabla `LLAVES_RSA`, o `false` si aún no existe.
  2. **`guardarLlavePublicaUsuario(int usuarioId, String llavePublicaB64)`**:
     * Ejecuta un `INSERT INTO LLAVES_RSA (usuario_id, llave_publica) VALUES (?, ?)` con cláusula `ON CONFLICT(usuario_id) DO UPDATE`.
     * Guarda la cadena Base64 de la llave pública RSA de 3072 bits asociada al ID del usuario Presidente.

---

### 3.5. [`GestionLlavesPresidenteUseCase.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/ports/in/GestionLlavesPresidenteUseCase.java) y [`LlavesPresidenteService.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/domain/service/LlavesPresidenteService.java)
* **Ubicación:**
  * Puerto de Entrada: `ports/in/GestionLlavesPresidenteUseCase.java`
  * Servicio de Dominio: `domain/service/LlavesPresidenteService.java`
* **¿Por qué existen?** Representan el caso de uso de negocio: *"Cuando el Presidente inicia sesión, asegurar que tenga su par de llaves RSA creado sin sobrescribirlas si ya existen"*.
* **¿Qué hay dentro del método `asegurarLlavesPresidente(int usuarioId)`?**
  1. Define la constante de ruta donde vive la llave privada local del Presidente: `claves_usuarios/Presidente/priv_Presidente.pem`.
  2. Consulta dos banderas:
     * `existeEnBD`: pregunta a `llavesRSARepositoryPort` si ya está la llave pública en la tabla `LLAVES_RSA`.
     * `existePrivadaEnDisco`: verifica con `Files.exists(RUTA_PRIV_PRESIDENTE)` si el archivo `.pem` privado ya está en la carpeta.
  3. **Condición de no sobrescritura:** Si ambas son `true` (`if (existeEnBD && existePrivadaEnDisco) return;`), termina de inmediato para **no reemplazar** las llaves del Presidente en futuros inicios de sesión.
  4. **Generación e inyección:** Si no existen:
     * Llama a `anonimatoRSAPort.generarParLlavesRSA()` para crear el par de 3072 bits.
     * Guarda la **llave privada** en `claves_usuarios/Presidente/priv_Presidente.pem` cumpliendo con la regla *Zero-Knowledge* (la llave privada nunca entra a la base de datos).
     * Codifica la **llave pública** en Base64 y la inyecta en la tabla `LLAVES_RSA` de SQLite.

---

### 3.6. Conexión en [`AuthController.java`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/java/com/concurso/sistema_votacion/adapters/in/web/AuthController.java) y [`firma_a_ciegas.html`](file:///c:/proyecto_Criptografia/sistema-votacion/src/main/resources/static/firma_a_ciegas.html)
1. **En `AuthController.java` (`adapters/in/web/`):**
   * Recibe por constructor los tres puertos de entrada (`GestionLlavesJuezUseCase`, `GestionLlavesPintorUseCase`, `GestionLlavesPresidenteUseCase`).
   * En el método `login(...)`, después de comprobar el hash SHA-256 de la contraseña en la tabla `USUARIOS`, revisa el rol:
     ```java
     else if ("PRESIDENTE".equalsIgnoreCase(rol)) {
         gestionLlavesPresidenteUseCase.asegurarLlavesPresidente(idUsuario);
     }
     ```
   * Así garantiza que en el primer login del Presidente (**JUAN PABLO**) queden listas tanto su llave pública en la BD como su llave privada en `claves_usuarios/Presidente/priv_Presidente.pem`.
2. **En `firma_a_ciegas.html` (`src/main/resources/static/`):**
   * Permite al Presidente cargar manualmente su archivo `priv_Presidente.pem` desde el explorador de archivos (`#btnCargarLlave`).
   * Filtra en tiempo real las actas pendientes por nombre de obra o juez (`#inputFiltroTabla`).
   * Permite seleccionar una fila individual o todas las filas visibles (`#chkSeleccionarTodo`), habilitando dinámicamente el botón **"Firmar"** (`#btnFirmar`) para aplicar la firma a ciegas sobre los votos seleccionados.

