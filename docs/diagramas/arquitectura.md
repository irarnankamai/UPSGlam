\# Arquitectura del sistema UPSGlam



\## Arquitectura general



```mermaid

flowchart TB

&#x20;   APP\["UPSGlam Android<br/>Flutter / Dart"]



&#x20;   subgraph DOCKER\["Docker Compose - WSL2"]

&#x20;       JAVA\["Backend Java<br/>Spring WebFlux<br/>Puerto 8080"]

&#x20;       PYTHON\["Servicio REST Python<br/>FastAPI / PyCUDA<br/>Puerto interno 8000"]

&#x20;       GPU\["NVIDIA GeForce RTX 3070<br/>CUDA - 8 GB VRAM"]

&#x20;       KERNELS\["Mean - Sharpen - Laplacian<br/>Gaussian - Sepia - UPS"]



&#x20;       JAVA -->|"REST + clave interna"| PYTHON

&#x20;       PYTHON -->|"Transferencia H2D"| GPU

&#x20;       GPU --> KERNELS

&#x20;       KERNELS -->|"Resultado CUDA"| GPU

&#x20;       GPU -->|"Transferencia D2H"| PYTHON

&#x20;       PYTHON -->|"PNG, SHA-256 y metricas"| JAVA

&#x20;   end



&#x20;   subgraph CLOUD\["Supabase Cloud"]

&#x20;       AUTH\["Supabase Auth"]

&#x20;       DB\["PostgreSQL + RLS"]

&#x20;       STORAGE\["Storage privado"]

&#x20;       REALTIME\["Supabase Realtime"]

&#x20;   end



&#x20;   APP -->|"HTTPS - Autenticacion"| AUTH

&#x20;   APP -->|"REST + JWT"| JAVA

&#x20;   JAVA -->|"Validacion de usuario"| AUTH

&#x20;   JAVA -->|"Persistencia de trabajos"| DB

&#x20;   JAVA -->|"Originales y resultados"| STORAGE

&#x20;   JAVA -->|"Resultado autorizado"| APP

&#x20;   APP -->|"Operaciones sociales + RLS"| DB

&#x20;   DB --> REALTIME

&#x20;   REALTIME -->|"Likes y comentarios"| APP



&#x20;   classDef mobile fill:#dbeafe,stroke:#2563eb,color:#172554

&#x20;   classDef backend fill:#dcfce7,stroke:#16a34a,color:#14532d

&#x20;   classDef gpu fill:#fef3c7,stroke:#ca8a04,color:#713f12



&#x20;   class APP mobile

&#x20;   class JAVA,AUTH,DB,STORAGE,REALTIME backend

&#x20;   class PYTHON,GPU,KERNELS gpu

```



\## Flujo de procesamiento



```mermaid

sequenceDiagram

&#x20;   participant A as Flutter Android

&#x20;   participant J as Java WebFlux

&#x20;   participant S as Supabase

&#x20;   participant P as Python REST

&#x20;   participant G as GPU CUDA



&#x20;   A->>S: Autenticacion

&#x20;   S-->>A: JWT

&#x20;   A->>J: Imagen, filtro, parametros y JWT

&#x20;   J->>S: Validar identidad

&#x20;   S-->>J: Usuario autenticado

&#x20;   J->>J: Validar entrada y concurrencia

&#x20;   J->>S: Crear trabajo PENDING

&#x20;   J->>S: Guardar imagen original

&#x20;   J->>S: Actualizar a PROCESSING

&#x20;   J->>P: Solicitud REST autenticada

&#x20;   P->>G: Transferir datos y ejecutar kernel

&#x20;   G-->>P: Resultado y tiempo CUDA

&#x20;   P-->>J: PNG, metricas y SHA-256

&#x20;   J->>S: Guardar resultado

&#x20;   J->>S: Actualizar trabajo SUCCESS

&#x20;   J-->>A: Identificador y metricas

&#x20;   A->>J: Solicitar imagen procesada

&#x20;   J->>S: Verificar autorizacion

&#x20;   S-->>J: Resultado autorizado

&#x20;   J-->>A: Imagen PNG

```



\## Responsabilidades



| Componente | Responsabilidad |

|---|---|

| Flutter | Interfaz, autenticacion, filtros, historial y comunidad |

| Java WebFlux | Validacion, autorizacion, orquestacion y concurrencia |

| Python REST | Preparacion de imagenes y ejecucion PyCUDA |

| GPU NVIDIA | Procesamiento paralelo de pixeles |

| PostgreSQL | Persistencia de usuarios, trabajos y actividad social |

| Storage | Almacenamiento privado de imagenes |

| Realtime | Actualizacion de likes y comentarios |

| Docker Compose | Despliegue y comunicacion entre servicios |



\## Modelo entidad-relacion



!\[Modelo entidad-relacion](modelo\_entidad\_relacion.png)



\## Seguridad



\- Autenticacion mediante Supabase Auth.

\- Validacion de identidad en el backend Java.

\- Comunicacion interna protegida mediante clave de servicio.

\- Politicas Row Level Security.

\- Buckets privados.

\- Descarga de resultados mediante autorizacion en el backend.

\- Control de concurrencia y rechazo HTTP 429.

\- Verificacion de integridad mediante SHA-256.

\- Credenciales almacenadas fuera del repositorio.



\## Limitaciones del despliegue academico



El backend se publica localmente en 127.0.0.1:8080.

El servicio Python no expone su puerto al host.

El APK utiliza 10.0.2.2:8080 para acceder al backend

desde el emulador Android.



Para un despliegue productivo se requiere configurar

HTTPS, conectividad externa y firma de distribucion Android.

