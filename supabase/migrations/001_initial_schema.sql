
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 001_initial_schema.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Estructura inicial de la base de datos
-- =========================================================

BEGIN;

-- =========================================================
-- 1. PERFILES DE USUARIOS
-- =========================================================

CREATE TABLE public.profiles (
    id UUID PRIMARY KEY
        REFERENCES auth.users(id) ON DELETE CASCADE,

    display_name VARCHAR(80) NOT NULL,

    bio VARCHAR(500),

    avatar_path TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT profiles_name_check
        CHECK (
            CHAR_LENGTH(BTRIM(display_name))
            BETWEEN 1 AND 80
        )
);

-- =========================================================
-- 2. IMAGENES ORIGINALES
-- =========================================================

CREATE TABLE public.images (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    user_id UUID NOT NULL
        REFERENCES public.profiles(id)
        ON DELETE CASCADE,

    original_name VARCHAR(255) NOT NULL,

    storage_path TEXT NOT NULL UNIQUE,

    content_type VARCHAR(50) NOT NULL,

    size_bytes BIGINT NOT NULL,

    width INTEGER NOT NULL,

    height INTEGER NOT NULL,

    sha256 VARCHAR(64) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT images_id_owner_unique
        UNIQUE (id, user_id),

    CONSTRAINT images_format_check
        CHECK (
            content_type IN (
                'image/jpeg',
                'image/png'
            )
        ),

    CONSTRAINT images_size_check
        CHECK (
            size_bytes BETWEEN 1 AND 20971520
        ),

    CONSTRAINT images_width_check
        CHECK (width BETWEEN 1 AND 4096),

    CONSTRAINT images_height_check
        CHECK (height BETWEEN 1 AND 4096),

    CONSTRAINT images_sha256_check
        CHECK (sha256 ~ '^[a-f0-9]{64}$')
);

-- =========================================================
-- 3. HISTORIAL DE PROCESAMIENTO CUDA
-- =========================================================

CREATE TABLE public.processing_jobs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    user_id UUID NOT NULL
        REFERENCES public.profiles(id)
        ON DELETE CASCADE,

    image_id UUID,

    filter VARCHAR(30) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    width INTEGER,

    height INTEGER,

    block_x INTEGER,
    block_y INTEGER,
    block_z INTEGER,

    grid_x INTEGER,
    grid_y INTEGER,
    grid_z INTEGER,

    total_threads BIGINT,

    kernel_ms DOUBLE PRECISION,

    processing_ms DOUBLE PRECISION,

    gpu_name VARCHAR(150),

    parameters JSONB NOT NULL DEFAULT '{}'::JSONB,

    output_path TEXT UNIQUE,

    output_bytes BIGINT,

    output_sha256 VARCHAR(64),

    error_code VARCHAR(80),

    error_message TEXT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    started_at TIMESTAMPTZ,

    finished_at TIMESTAMPTZ,

    CONSTRAINT jobs_id_owner_unique
        UNIQUE (id, user_id),

    CONSTRAINT jobs_image_owner_fk
        FOREIGN KEY (image_id, user_id)
        REFERENCES public.images(id, user_id)
        ON DELETE CASCADE,

    CONSTRAINT jobs_filter_check
        CHECK (
            filter IN (
                'mean',
                'sharpen',
                'laplacian',
                'gaussian',
                'sepia',
                'ups'
            )
        ),

    CONSTRAINT jobs_status_check
        CHECK (
            status IN (
                'PENDING',
                'PROCESSING',
                'SUCCESS',
                'FAILED',
                'REJECTED'
            )
        ),

    CONSTRAINT jobs_width_check
        CHECK (width BETWEEN 1 AND 4096),

    CONSTRAINT jobs_height_check
        CHECK (height BETWEEN 1 AND 4096),

    CONSTRAINT jobs_block_check
        CHECK (
            block_x > 0 AND
            block_y > 0 AND
            block_z > 0 AND
            block_x::BIGINT * block_y * block_z <= 1024
        ),

    CONSTRAINT jobs_grid_check
        CHECK (
            grid_x > 0 AND
            grid_y > 0 AND
            grid_z > 0
        ),

    CONSTRAINT jobs_threads_check
        CHECK (
            total_threads > 0 AND
            total_threads =
                block_x::BIGINT *
                block_y *
                block_z *
                grid_x *
                grid_y *
                grid_z
        ),

    CONSTRAINT jobs_kernel_time_check
        CHECK (
            kernel_ms >= 0 AND
            kernel_ms < 'Infinity'::DOUBLE PRECISION
        ),

    CONSTRAINT jobs_processing_time_check
        CHECK (
            processing_ms >= 0 AND
            processing_ms < 'Infinity'::DOUBLE PRECISION
        ),

    CONSTRAINT jobs_output_size_check
        CHECK (output_bytes > 0),

    CONSTRAINT jobs_output_hash_check
        CHECK (
            output_sha256 ~ '^[a-f0-9]{64}$'
        ),

    CONSTRAINT jobs_parameters_check
        CHECK (
            jsonb_typeof(parameters) = 'object'
        ),

    CONSTRAINT jobs_dates_check
        CHECK (
            (started_at IS NULL OR started_at >= created_at)
            AND
            (finished_at IS NULL OR finished_at >= created_at)
            AND
            (
                finished_at IS NULL OR
                started_at IS NULL OR
                finished_at >= started_at
            )
        ),

    CONSTRAINT jobs_terminal_status_check
        CHECK (
            status NOT IN (
                'SUCCESS',
                'FAILED',
                'REJECTED'
            )
            OR finished_at IS NOT NULL
        ),

    CONSTRAINT jobs_success_check
        CHECK (
            status <> 'SUCCESS'
            OR (
                image_id IS NOT NULL
                AND width IS NOT NULL
                AND height IS NOT NULL
                AND block_x IS NOT NULL
                AND block_y IS NOT NULL
                AND block_z IS NOT NULL
                AND grid_x IS NOT NULL
                AND grid_y IS NOT NULL
                AND grid_z IS NOT NULL
                AND total_threads IS NOT NULL
                AND kernel_ms IS NOT NULL
                AND processing_ms IS NOT NULL
                AND gpu_name IS NOT NULL
                AND output_path IS NOT NULL
                AND output_bytes IS NOT NULL
                AND output_sha256 IS NOT NULL
                AND started_at IS NOT NULL
                AND finished_at IS NOT NULL
                AND error_code IS NULL
                AND error_message IS NULL
            )
        ),

    CONSTRAINT jobs_error_check
        CHECK (
            status NOT IN ('FAILED', 'REJECTED')
            OR error_code IS NOT NULL
        )
);

-- =========================================================
-- 4. PUBLICACIONES
-- =========================================================

CREATE TABLE public.posts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    user_id UUID NOT NULL
        REFERENCES public.profiles(id)
        ON DELETE CASCADE,

    job_id UUID NOT NULL UNIQUE,

    caption VARCHAR(1000),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT posts_job_owner_fk
        FOREIGN KEY (job_id, user_id)
        REFERENCES public.processing_jobs(id, user_id)
        ON DELETE CASCADE
);

-- =========================================================
-- 5. LIKES
-- =========================================================

CREATE TABLE public.likes (
    post_id UUID NOT NULL
        REFERENCES public.posts(id)
        ON DELETE CASCADE,

    user_id UUID NOT NULL
        REFERENCES public.profiles(id)
        ON DELETE CASCADE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    PRIMARY KEY (post_id, user_id)
);

-- =========================================================
-- 6. COMENTARIOS
-- =========================================================

CREATE TABLE public.comments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    post_id UUID NOT NULL
        REFERENCES public.posts(id)
        ON DELETE CASCADE,

    user_id UUID NOT NULL
        REFERENCES public.profiles(id)
        ON DELETE CASCADE,

    content VARCHAR(1000) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT comments_content_check
        CHECK (
            CHAR_LENGTH(BTRIM(content))
            BETWEEN 1 AND 1000
        )
);

-- =========================================================
-- 7. INDICES
-- =========================================================

CREATE INDEX idx_images_user_created
    ON public.images(user_id, created_at DESC);

CREATE INDEX idx_jobs_user_created
    ON public.processing_jobs(user_id, created_at DESC);

CREATE INDEX idx_jobs_image
    ON public.processing_jobs(image_id);

CREATE INDEX idx_jobs_status
    ON public.processing_jobs(status);

CREATE INDEX idx_jobs_filter_created
    ON public.processing_jobs(filter, created_at DESC);

CREATE INDEX idx_posts_created
    ON public.posts(created_at DESC);

CREATE INDEX idx_posts_user_created
    ON public.posts(user_id, created_at DESC);

CREATE INDEX idx_likes_user
    ON public.likes(user_id);

CREATE INDEX idx_comments_post_created
    ON public.comments(post_id, created_at);

CREATE INDEX idx_comments_user
    ON public.comments(user_id);

-- =========================================================
-- 8. ACTIVACION INICIAL DE SEGURIDAD RLS
-- =========================================================

ALTER TABLE public.profiles
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.images
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.processing_jobs
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.posts
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.likes
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.comments
    ENABLE ROW LEVEL SECURITY;

COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 001
-- =========================================================
