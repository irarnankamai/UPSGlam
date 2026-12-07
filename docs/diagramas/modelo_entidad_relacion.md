
# Modelo entidad-relación — UPSGlam

## Universidad Politécnica Salesiana

Proyecto integrador de Computación Paralela.

Base de datos: PostgreSQL mediante Supabase.

## Diagrama entidad-relación

```mermaid
erDiagram

    AUTH_USERS ||--o| PROFILES : identifica
    PROFILES ||--o{ IMAGES : posee
    PROFILES ||--o{ PROCESSING_JOBS : solicita
    IMAGES |o--o{ PROCESSING_JOBS : procesa
    PROCESSING_JOBS ||--o| POSTS : genera
    PROFILES ||--o{ POSTS : publica
    PROFILES ||--o{ LIKES : registra
    PROFILES ||--o{ COMMENTS : escribe
    POSTS ||--o{ LIKES : recibe
    POSTS ||--o{ COMMENTS : contiene

    AUTH_USERS {
        uuid id PK
    }

    PROFILES {
        uuid id PK,FK
        varchar80 display_name
        varchar500 bio "Nullable"
        text avatar_path "Nullable"
        timestamptz created_at
        timestamptz updated_at
    }

    IMAGES {
        uuid id PK
        uuid user_id FK
        varchar255 original_name
        text storage_path UK
        varchar50 content_type
        bigint size_bytes
        integer width
        integer height
        varchar64 sha256
        timestamptz created_at
    }

    PROCESSING_JOBS {
        uuid id PK
        uuid user_id FK
        uuid image_id FK "Nullable"
        varchar30 filter
        varchar20 status
        integer width "Nullable"
        integer height "Nullable"
        integer block_x "Nullable"
        integer block_y "Nullable"
        integer block_z "Nullable"
        integer grid_x "Nullable"
        integer grid_y "Nullable"
        integer grid_z "Nullable"
        bigint total_threads "Nullable"
        double_precision kernel_ms "Nullable"
        double_precision processing_ms "Nullable"
        varchar150 gpu_name "Nullable"
        jsonb parameters
        text output_path UK "Nullable"
        bigint output_bytes "Nullable"
        varchar64 output_sha256 "Nullable"
        varchar80 error_code "Nullable"
        text error_message "Nullable"
        timestamptz created_at
        timestamptz started_at "Nullable"
        timestamptz finished_at "Nullable"
    }

    POSTS {
        uuid id PK
        uuid user_id FK
        uuid job_id FK,UK
        varchar1000 caption "Nullable"
        timestamptz created_at
        timestamptz updated_at
    }

    LIKES {
        uuid post_id PK,FK
        uuid user_id PK,FK
        timestamptz created_at
    }

    COMMENTS {
        uuid id PK
        uuid post_id FK
        uuid user_id FK
        varchar1000 content
        timestamptz created_at
        timestamptz updated_at
    }
```

## 1. Descripción del modelo

El modelo contiene seis tablas propias del esquema
public y 57 atributos. La tabla auth.users pertenece
al esquema de autenticación administrado por Supabase.

Los tipos varcharN del diagrama representan
character varying(N) de PostgreSQL.

Los atributos marcados como Nullable permiten NULL.
Los demás atributos de las seis tablas propias
tienen la restricción NOT NULL.

## 2. Relaciones y cardinalidades

| Entidad origen | Entidad destino | Cardinalidad |
|---|---|---|
| auth.users | profiles | 1 a 0..1 |
| profiles | images | 1 a 0..N |
| profiles | processing_jobs | 1 a 0..N |
| images | processing_jobs | 0..1 a 0..N |
| processing_jobs | posts | 1 a 0..1 |
| profiles | posts | 1 a 0..N |
| profiles | likes | 1 a 0..N |
| profiles | comments | 1 a 0..N |
| posts | likes | 1 a 0..N |
| posts | comments | 1 a 0..N |

La creación automática de perfiles se realiza
mediante un trigger asociado a auth.users.

## 3. Integridad referencial

Todas las claves foráneas implementadas en las
seis tablas propias utilizan ON DELETE CASCADE.

### Claves primarias

- profiles: id.
- images: id.
- processing_jobs: id.
- posts: id.
- comments: id.
- likes: clave compuesta (post_id, user_id).

### Claves foráneas compuestas

- processing_jobs (image_id, user_id)
  referencia images (id, user_id).

- posts (job_id, user_id)
  referencia processing_jobs (id, user_id).

Estas restricciones garantizan la coincidencia
del propietario entre las entidades relacionadas.

### Restricciones UNIQUE

- images (id, user_id).
- images (storage_path).
- processing_jobs (id, user_id).
- processing_jobs (output_path).
- posts (job_id).

La clave primaria compuesta de likes impide
registrar más de un like por usuario y publicación.

## 4. Restricciones de imágenes

- Formatos permitidos: image/jpeg e image/png.
- Ancho y alto: entre 1 y 4096 píxeles.
- Tamaño máximo del original: 20 MiB.
- Hash SHA-256: 64 caracteres hexadecimales.
- Ruta de almacenamiento asociada al propietario.

Rutas válidas:

user_id/image_id/original.jpg

user_id/image_id/original.png

## 5. Restricciones de procesamiento CUDA

Filtros permitidos:

- mean
- sharpen
- laplacian
- gaussian
- sepia
- ups

Estados permitidos:

- PENDING
- PROCESSING
- SUCCESS
- FAILED
- REJECTED

El identificador processing_jobs.id representa
el identificador persistente de cada procesamiento.

Los trabajos exitosos requieren una imagen asociada,
dimensiones, configuración CUDA, métricas, nombre
de GPU, archivo de salida, hash y fechas de ejecución.

Los trabajos fallidos o rechazados requieren
un código de error.

Las métricas pueden ser nulas cuando no existe
una ejecución CUDA válida que permita medirlas.

El tamaño máximo del resultado es de 50 MiB.

Ruta del resultado:

user_id/job_id/result.png

## 6. Métricas de ejecución paralela

La tabla processing_jobs registra:

- Identificador del procesamiento.
- Identificador del usuario.
- Filtro aplicado.
- Dimensiones de la imagen.
- Dimensiones del bloque CUDA.
- Dimensiones de la malla CUDA.
- Número total de hilos lanzados.
- Tiempo del kernel en milisegundos.
- Tiempo de procesamiento en milisegundos.
- Nombre de la GPU.
- Parámetros del filtro.
- Estado de ejecución.
- Información de errores.
- Fechas de ejecución.

El número total de hilos se calcula mediante:

total_threads =
    block_x * block_y * block_z *
    grid_x * grid_y * grid_z

Cada bloque admite un máximo de 1024 hilos.

## 7. Seguridad

Las seis tablas propias tienen habilitado
Row Level Security (RLS).

Los usuarios autenticados pueden consultar
sus propias imágenes y procesamientos.

La escritura de imágenes y métricas se reserva
al componente autorizado del servidor.

Los identificadores y fechas protegidos son
generados automáticamente por PostgreSQL.

Los usuarios pueden realizar operaciones sociales
según las políticas de propiedad establecidas.

## 8. Almacenamiento

Buckets privados:

| Bucket | Contenido | Tamaño máximo |
|---|---|---|
| originals | JPEG y PNG | 20 MiB |
| processed | PNG | 50 MiB |

La entrega de imágenes procesadas se realizará
mediante el backend Java y la función
authorize_processed_download.

La integración del endpoint Java será validada
en la siguiente etapa del proyecto.

## 9. Realtime

Las tablas publicadas en supabase_realtime son:

- posts
- likes
- comments

Las tablas profiles, images y processing_jobs
no pertenecen a dicha publicación.

## 10. Fuente de verificación

Modelo elaborado a partir de las consultas
information_schema.columns y pg_constraint
ejecutadas en la base de datos real de UPSGlam.

Migraciones de referencia:

- 001_initial_schema.sql
- 002_functions_triggers.sql
- 003_rls_policies.sql
- 004_storage.sql
- 005_realtime.sql
- 006_secure_image_delivery.sql
