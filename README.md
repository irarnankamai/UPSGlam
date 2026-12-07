\# UNIVERSIDAD POLITÉCNICA SALESIANA (UPS)



\# UPSGlam



\## Sistema distribuido de procesamiento paralelo de imágenes mediante CUDA



!\[Java](https://img.shields.io/badge/Java-25-orange)

!\[Spring WebFlux](https://img.shields.io/badge/Spring\_WebFlux-4.0.10-green)

!\[CUDA](https://img.shields.io/badge/CUDA-12.8.1-76B900)

!\[Flutter](https://img.shields.io/badge/Flutter-3.50.1-blue)

!\[Docker](https://img.shields.io/badge/Docker-Compose-2496ED)

!\[Supabase](https://img.shields.io/badge/Supabase-PostgreSQL-3ECF8E)

!\[Version](https://img.shields.io/badge/Version-1.0.0-blue)



\## 1. Información académica



| Campo | Información |

|---|---|

| Universidad | Universidad Politécnica Salesiana |

| Sede | Cuenca |

| Asignatura | Computación Paralela |

| Proyecto | UPSGlam |

| Grupo | B |

| Autor | Irar Nankamai |

| Año | 2026 |

| Versión | 1.0.0 |



\## 2. Descripción del proyecto



UPSGlam es una aplicación móvil Android que permite

procesar imágenes mediante computación paralela en una

GPU NVIDIA utilizando kernels CUDA desarrollados en

PyCUDA.



El sistema integra una aplicación Flutter, un backend

reactivo Java Spring WebFlux, un servicio REST Python,

Supabase y Docker Compose.



Los usuarios pueden autenticarse, seleccionar fotografías,

aplicar filtros, consultar métricas de ejecución CUDA,

revisar su historial y compartir resultados mediante

publicaciones, likes y comentarios en tiempo real.



\## 3. Objetivos



\### Objetivo general



Desarrollar un sistema distribuido de procesamiento

paralelo de imágenes mediante CUDA, integrando una

aplicación móvil, servicios REST, persistencia segura

y mecanismos de evaluación experimental.



\### Objetivos específicos



\- Implementar seis kernels CUDA propios.

\- Integrar el procesamiento GPU mediante PyCUDA.

\- Desarrollar un backend reactivo con Spring WebFlux.

\- Implementar una aplicación móvil mediante Flutter.

\- Gestionar autenticación y persistencia con Supabase.

\- Implementar funcionalidades sociales en tiempo real.

\- Contenerizar los servicios mediante Docker Compose.

\- Validar resultados, seguridad y rendimiento.

\- Evaluar carga, estrés, recuperación y repetibilidad.



\## 4. Arquitectura del sistema



UPSGlam utiliza una arquitectura distribuida compuesta

por una aplicación móvil, un backend Java, un servicio

Python/PyCUDA y servicios administrados de Supabase.



```mermaid

flowchart LR

&#x20;   A\["Flutter Android"] --> B\["Java WebFlux"]

&#x20;   B --> C\["Python REST"]

&#x20;   C --> D\["GPU CUDA"]

&#x20;   B <--> E\["Supabase"]

&#x20;   A <--> E

```



La comunicación entre los servicios Java y Python

se realiza mediante la red interna de Docker Compose.



Documentación:



\- \[Arquitectura y flujo de procesamiento](docs/diagramas/arquitectura.md)

\- \[Modelo entidad-relación](docs/diagramas/modelo\_entidad\_relacion.md)



\## 5. Tecnologías utilizadas



| Tecnología | Versión o componente |

|---|---|

| Java | Temurin 25.0.5.1 |

| Spring Boot / WebFlux | 4.0.10 |

| Maven | 3.9.11 |

| CUDA Toolkit del contenedor | 12.8.1 |

| PyCUDA | 2025.1.2 |

| NumPy | 1.26.4 |

| Pillow | 11.3.0 |

| Flutter | 3.50.1 |

| Dart | 3.14.0 |

| Android SDK | 37 |

| Android Target SDK | 36 |

| Docker | 28.5.1 |

| Docker Compose | 2.40.0 |

| Supabase | Auth, PostgreSQL, Storage y Realtime |

| Apache JMeter | 5.6.3 |

| Java para JMeter | Temurin 17 |

| Matplotlib | 3.10.1 |



\## 6. Entorno experimental



| Recurso | Especificación |

|---|---|

| Sistema operativo | Windows 11 Pro |

| Procesador | Intel Core i9-12900K |

| Núcleos físicos | 16 |

| Procesadores lógicos | 24 |

| Memoria RAM | Aproximadamente 32 GB |

| GPU | NVIDIA GeForce RTX 3070 |

| Memoria GPU | 8 GB |

| Compute Capability | 8.6 |

| Driver NVIDIA | 610.60 |

| Contenedores | Docker Desktop con WSL2 |



\## 7. Kernels CUDA implementados



| Filtro | Archivo | Descripción |

|---|---|---|

| Mean | mean.cu | Suavizado mediante promedio 3x3 |

| Sharpen | sharpen.cu | Realce de detalles |

| Laplacian | laplacian.cu | Detección de bordes |

| Gaussian | gaussian.cu | Suavizado gaussiano 3x3 |

| Sepia | sepia.cu | Transformación cromática RGB |

| UPS | ups.cu | Composición del logotipo institucional |



Los kernels se encuentran en:



\[gpu-service/kernels](gpu-service/kernels)



El filtro institucional UPS permite personalizar la

opacidad y el tamaño relativo del logotipo.



\## 8. Modelo de paralelización



Cada hilo CUDA procesa un píxel de la imagen RGB.



Se utiliza una configuración bidimensional de bloques

de 16 x 16 hilos y una cuadrícula calculada a partir

de las dimensiones de entrada.



Para una imagen de 415 x 739 píxeles:



| Parámetro | Valor |

|---|---:|

| Píxeles | 306685 |

| Block | (16,16,1) |

| Grid | (26,47,1) |

| Bloques | 1222 |

| Hilos por bloque | 256 |

| Hilos lanzados | 312832 |

| Hilos fuera de los límites | 6147 |



Los kernels verifican los límites de la imagen.

Los filtros de convolución utilizan tratamiento

de bordes mediante replicación.



El tiempo del kernel se obtiene mediante eventos CUDA

sincronizados y se diferencia del tiempo total del

servicio Python y de la latencia HTTP.



\## 9. Estructura del repositorio



```text

UPSGlam/

├── backend-java/

├── gpu-service/

│   ├── app/

│   ├── assets/

│   ├── kernels/

│   └── Dockerfile

├── mobile-flutter/

├── supabase/

│   ├── migrations/

│   ├── seeds/

│   └── tests/

├── tests/

│   ├── functional/

│   └── jmeter/

├── docs/

│   ├── diagramas/

│   ├── informe/

│   └── presentacion/

├── evidencias/

├── releases/

├── scripts/

├── compose.yaml

├── .gitignore

└── README.md

```



\## 10. Modelo entidad-relación



La base de datos utiliza seis tablas propias:



\- profiles

\- images

\- processing\_jobs

\- posts

\- likes

\- comments



Estas tablas se relacionan con auth.users de Supabase.



!\[Modelo entidad-relación](docs/diagramas/modelo\_entidad\_relacion.png)



Las migraciones SQL incluyen restricciones de integridad,

transiciones de estado, políticas RLS, configuración

de Storage y publicación Realtime.



\## 11. Requisitos de instalación



\- Git.

\- Docker Desktop con Docker Compose y WSL2.

\- GPU NVIDIA compatible con CUDA.

\- Controlador NVIDIA compatible con el contenedor CUDA.

\- Proyecto Supabase.

\- Flutter SDK y Android SDK para recompilar el APK.

\- Emulador Android para ejecutar la configuración académica.

\- JMeter 5.6.3 y Java 17 para reproducir las pruebas de carga.



\## 12. Configuración de Supabase



Crear un proyecto Supabase y ejecutar las migraciones

SQL ubicadas en:



\[supabase/migrations](supabase/migrations)



Las migraciones deben ejecutarse en orden numérico.



Crear los usuarios de prueba cuando sea necesario

reproducir las pruebas funcionales y de rendimiento.



Copiar las plantillas de configuración:



```cmd

copy backend-java\\.env.example backend-java\\.env

copy gpu-service\\.env.example gpu-service\\.env

copy supabase\\.env.example supabase\\.env

```



Completar los valores reales de cada archivo local.



La clave interna del servicio GPU debe coincidir con

GPU\_INTERNAL\_API\_KEY del backend Java.



No publicar archivos .env ni credenciales administrativas.



\## 13. Despliegue mediante Docker Compose



Desde la raíz del proyecto:



```cmd

docker compose build

docker compose up -d

docker compose ps

```



Verificar el backend:



```cmd

curl http://127.0.0.1:8080/actuator/health

```



Resultado esperado:



```json

{"groups":\["liveness","readiness"],"status":"UP"}

```



Verificar la disponibilidad de la GPU:



```cmd

docker compose exec -T gpu-service nvidia-smi

```



Consultar el servicio Python desde su contenedor:



```cmd

docker compose exec -T gpu-service python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8000/health').read().decode())"

```



El servicio GPU permanece dentro de la red privada

de Docker y no publica su puerto al host.



Para detener los servicios:



```cmd

docker compose down

```



\## 14. API REST



\### Backend Java



| Método | Endpoint | Función |

|---|---|---|

| GET | /actuator/health | Estado del servicio |

| GET | /api/v1/system/status | Información del sistema |

| GET | /api/v1/auth/me | Identidad autenticada |

| POST | /api/v1/process | Procesamiento de imágenes |

| GET | /api/v1/history | Historial personal |

| GET | /api/v1/jobs/{id} | Detalle del procesamiento |

| GET | /api/v1/jobs/{id}/result | Descarga autorizada |



\### Servicio Python



| Método | Endpoint | Función |

|---|---|---|

| GET | /health | Estado del servicio GPU |

| GET | /api/v1/gpu/info | Información de la GPU |

| GET | /api/v1/filters | Filtros disponibles |

| POST | /api/v1/process | Ejecución CUDA |

| GET | /docs | Documentación OpenAPI |



Las operaciones protegidas requieren autenticación.



\## 15. Aplicación móvil



La aplicación permite:



\- Registro e inicio de sesión.

\- Selección de imágenes.

\- Aplicación de seis filtros CUDA.

\- Personalización del filtro institucional.

\- Visualización de métricas CUDA.

\- Historial personal.

\- Publicación de imágenes procesadas.

\- Likes y comentarios en tiempo real.

\- Gestión del perfil.



\### Evidencias de la aplicación



| Inicio de sesión | Pantalla principal |

|---|---|

| !\[Login](evidencias/entrega/08\_apk\_login.png) | !\[Home](evidencias/entrega/09\_apk\_home.png) |



| Gaussian | Filtro institucional UPS |

|---|---|

| !\[Gaussian](evidencias/entrega/10\_apk\_gaussian.png) | !\[UPS](evidencias/entrega/11\_apk\_filtro\_ups.png) |



| Historial | Comunidad |

|---|---|

| !\[Historial](evidencias/entrega/12\_apk\_historial.png) | !\[Comunidad](evidencias/entrega/13\_apk\_comunidad.png) |



\## 16. Compilación e instalación del APK



Ingresar al proyecto Flutter:



```cmd

cd mobile-flutter

flutter pub get

flutter analyze

flutter test

```



Crear config/app\_config.json a partir de la plantilla

config/app\_config.example.json.



Configurar la URL de Supabase, su clave publicable

y la URL del backend.



Para el emulador Android:



```text

http://10.0.2.2:8080

```



Compilar:



```cmd

flutter build apk --release --dart-define-from-file=config/app\_config.json

```



El APK se genera en:



```text

build/app/outputs/flutter-apk/app-release.apk

```



La distribución académica utiliza firma de depuración

y conectividad local mediante el emulador Android.



\## 17. Seguridad



El sistema incorpora:



\- Autenticación mediante Supabase Auth.

\- Validación de identidad en Java.

\- Políticas Row Level Security.

\- Aislamiento de imágenes e historial por usuario.

\- Almacenamiento privado.

\- Descarga autorizada de resultados.

\- Validación de formatos, dimensiones y tamaño.

\- Control de concurrencia.

\- Protección del servicio GPU mediante clave interna.

\- Verificación SHA-256.

\- Exclusión de credenciales mediante .gitignore.



La auditoría automatizada compara credenciales locales

con archivos candidatos a publicación sin mostrar

los valores sensibles.



\## 18. Pruebas funcionales



| Conjunto de pruebas | Resultado |

|---|---:|

| Validaciones CUDA | 55/55 |

| Pruebas Java | 152/152 |

| Pruebas funcionales con Docker Compose | 141/141 |

| Pruebas Flutter | 3/3 |



Las pruebas incluyen validación numérica, autenticación,

aislamiento de usuarios, persistencia, autorización,

procesamiento de imágenes, Realtime y recuperación

ante fallos del servicio GPU.



Los conjuntos corresponden a diferentes etapas y pueden

contener comprobaciones relacionadas o repetidas.



Evidencias:



\- \[GPU](evidencias/gpu)

\- \[Backend Java](evidencias/backend)

\- \[Supabase](evidencias/supabase)

\- \[Aplicación móvil](evidencias/mobile)

\- \[Docker Compose](evidencias/docker)

\- \[Pruebas funcionales](evidencias/funcionales)



\## 19. Evaluación de rendimiento



Las pruebas se realizaron con Apache JMeter 5.6.3

utilizando solicitudes autenticadas de procesamiento

y descarga de resultados.



Cada flujo exitoso verifica identidad, dimensiones,

métricas CUDA, tamaño e integridad SHA-256.



\### Escenarios experimentales



| Escenario | Usuarios virtuales | Intentos | Éxitos | Rechazos HTTP 429 |

|---|---:|---:|---:|---:|

| E1 - Baja | 1 | 10 | 10 | 0 |

| E2 - Moderada | 2 | 20 | 20 | 0 |

| E3 - Alta | 4 | 40 | 19 | 21 |

| E4 - Estrés | 8 | 80 | 17 | 63 |

| E5 - Recuperación | 1 | 5 | 5 | 0 |

| E6 - Repetibilidad | 2 | 20 | 20 | 0 |

| Total | - | 175 | 91 | 84 |



Incluyendo el piloto y el calentamiento:



\- 179 intentos de procesamiento.

\- 95 procesamientos exitosos.

\- 84 rechazos controlados.

\- 0 errores inesperados.



Los rechazos HTTP 429 corresponden al control de

admisión del sistema y no se contabilizan como

procesamientos exitosos.



\### Latencia de flujos exitosos



| Escenario | Mediana (ms) | P95 (ms) | Éxitos/s |

|---|---:|---:|---:|

| E1 | 4286.50 | 5607.65 | 0.202 |

| E2 | 3889.00 | 5099.30 | 0.444 |

| E3 | 3761.00 | 5066.50 | 0.521 |

| E4 | 3537.00 | 4776.00 | 0.567 |

| E5 | 3835.00 | 4942.80 | 0.230 |

| E6 | 3878.00 | 5901.90 | 0.421 |



La latencia de los flujos exitosos incluye procesamiento,

descarga y validaciones del cliente experimental.



El escenario E2 presentó el mayor rendimiento observado

entre los escenarios principales sin rechazos.



Los escenarios E3 y E4 aumentaron los rechazos controlados

debido al límite de concurrencia configurado.



\### Resultados gráficos



Consultar las once gráficas experimentales y los archivos

consolidados en:



\[evidencias/rendimiento](evidencias/rendimiento)



\## 20. Recuperación y repetibilidad



Se realizó una interrupción controlada del servicio GPU.



El backend respondió HTTP 503 y registró un trabajo FAILED

sin inventar métricas de ejecución CUDA.



Después de restaurar el servicio se verificó un nuevo

procesamiento exitoso.



En el escenario E5 posterior a la carga de estrés se

completaron cinco de cinco solicitudes sin errores

ni rechazos.



La repetición del escenario moderado E6 obtuvo veinte

procesamientos exitosos de veinte intentos.



\## 21. Reproducibilidad experimental



Los planes JMeter y scripts se encuentran en:



\[tests/jmeter](tests/jmeter)



El análisis estadístico se realiza mediante Python,

NumPy y Matplotlib.



Se conservan:



\- Archivos JTL originales.

\- Registros experimentales.

\- Métricas GPU y Docker.

\- Archivos CSV y JSON consolidados.

\- Once gráficas experimentales.

\- Manifiesto SHA-256 de 46 archivos.

\- Dependencias exactas del entorno de análisis.



La imagen de análisis original es upsglam-analysis:1.0.



La versión 1.1 utiliza requirements.lock.txt y conserva

las mismas versiones de dependencias verificadas.



\## 22. Distribución del APK



| Característica | Valor |

|---|---|

| Archivo | UPSGlam-v1.0.0.apk |

| Versión | 1.0.0 |

| VersionCode | 1 |

| Tamaño | 53537511 bytes |

| Tamaño MiB | 51.06 |

| Identificador | ec.edu.ups.upsglam |

| Android mínimo | API 24 |

| Target SDK | API 36 |

| Compilación | Release |

| Firma | Depuración |



SHA-256:



```text

e9377a40b1ab8c14dbb5929395310f182985957ccec8bc623b6db7c58803cb88

```



\[Archivo de integridad SHA256SUMS.txt](releases/SHA256SUMS.txt)



El APK está destinado a distribución académica

mediante GitHub Releases.



\## 23. Validación del APK release



Se verificó la instalación del APK y se ejecutaron

procesamientos reales mediante la GPU RTX 3070.



| Filtro | Kernel CUDA (ms) | Servicio Python (ms) | Estado |

|---|---:|---:|---|

| Gaussian | 4.125248 | 107.034691 | SUCCESS |

| UPS | 0.158720 | 93.952955 | SUCCESS |



Los identificadores, métricas y resultados fueron

correlacionados entre Java, Python y Supabase.



Estas mediciones corresponden a ejecuciones individuales

y no representan una comparación estadística entre filtros.



\[Evidencias de entrega](evidencias/entrega)



\## 24. Limitaciones



\- El despliegue actual está orientado a un entorno académico.

\- El APK utiliza firma de depuración.

\- La conexión local está configurada para el emulador.

\- El backend admite dos procesamientos concurrentes.

\- La evaluación de carga utiliza una imagen de referencia.

\- Los usuarios virtuales comparten dos identidades de prueba.

\- Las métricas de utilización GPU son muestras globales

&#x20; del dispositivo.

\- No se realizó una comparación experimental CPU versus GPU

&#x20; dentro de esta evaluación integradora.

\- La configuración productiva requiere HTTPS, firma de

&#x20; distribución y conectividad externa segura.



\## 25. Conclusiones



UPSGlam integra computación paralela mediante CUDA,

servicios REST, programación reactiva, almacenamiento

seguro y desarrollo móvil.



Los seis filtros fueron implementados y validados

utilizando una GPU NVIDIA real.



Las pruebas funcionales y experimentales demuestran

la integración de los componentes, la integridad de

los resultados, el control de concurrencia y la

recuperación ante fallos controlados.



El proyecto proporciona código fuente, configuraciones,

evidencias y procedimientos para facilitar su reproducción.



\## 26. Referencias técnicas



\- NVIDIA CUDA:

&#x20; https://docs.nvidia.com/cuda/



\- PyCUDA:

&#x20; https://documen.tician.de/pycuda/



\- Spring WebFlux:

&#x20; https://docs.spring.io/spring-framework/reference/web/webflux.html



\- Flutter:

&#x20; https://docs.flutter.dev/



\- Supabase:

&#x20; https://supabase.com/docs



\- Docker Compose:

&#x20; https://docs.docker.com/compose/



\- Apache JMeter:

&#x20; https://jmeter.apache.org/usermanual/



\---



Universidad Politécnica Salesiana - Sede Cuenca



Proyecto integrador de Computación Paralela - 2026

