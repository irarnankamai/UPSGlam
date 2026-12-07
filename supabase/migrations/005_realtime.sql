
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 005_realtime.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Interacciones sociales en tiempo real
-- =========================================================

BEGIN;

-- =========================================================
-- 1. VERIFICAR PUBLICACION DE SUPABASE REALTIME
-- =========================================================

DO $$
BEGIN

    IF NOT EXISTS (
        SELECT 1
        FROM pg_publication
        WHERE pubname = 'supabase_realtime'
    ) THEN

        RAISE EXCEPTION
            'No existe la publicacion supabase_realtime';

    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_publication
        WHERE pubname = 'supabase_realtime'
        AND puballtables = true
    ) THEN

        RAISE EXCEPTION
            'Realtime esta configurado para todas las tablas';

    END IF;

END;
$$;


-- =========================================================
-- 2. HABILITAR TABLAS SOCIALES EN REALTIME
-- =========================================================

DO $$
DECLARE
    target_table TEXT;
BEGIN

    FOREACH target_table IN ARRAY
        ARRAY[
            'posts',
            'likes',
            'comments'
        ]
    LOOP

        IF NOT EXISTS (
            SELECT 1
            FROM pg_publication_tables
            WHERE pubname = 'supabase_realtime'
            AND schemaname = 'public'
            AND tablename = target_table
        ) THEN

            EXECUTE format(
                'ALTER PUBLICATION supabase_realtime
                 ADD TABLE public.%I',
                target_table
            );

        END IF;

    END LOOP;

END;
$$;


-- =========================================================
-- 3. CONFIGURAR IDENTIDAD DE REPLICACION
-- =========================================================

-- Las tres tablas tienen claves primarias.
-- DEFAULT permite identificar registros mediante sus claves.

ALTER TABLE public.posts
REPLICA IDENTITY DEFAULT;

ALTER TABLE public.likes
REPLICA IDENTITY DEFAULT;

ALTER TABLE public.comments
REPLICA IDENTITY DEFAULT;


-- =========================================================
-- 4. VERIFICAR QUE LAS TABLAS PRIVADAS NO ESTEN PUBLICADAS
-- =========================================================

DO $$
BEGIN

    IF EXISTS (
        SELECT 1
        FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
        AND schemaname = 'public'
        AND tablename IN (
            'profiles',
            'images',
            'processing_jobs'
        )
    ) THEN

        RAISE EXCEPTION
            'Se detectaron tablas privadas en Realtime';

    END IF;

END;
$$;


-- =========================================================
-- 5. VERIFICAR EVENTOS NECESARIOS
-- =========================================================

DO $$
BEGIN

    IF NOT EXISTS (
        SELECT 1
        FROM pg_publication
        WHERE pubname = 'supabase_realtime'
        AND pubinsert = true
        AND pubupdate = true
        AND pubdelete = true
    ) THEN

        RAISE EXCEPTION
            'Realtime no tiene habilitados los eventos requeridos';

    END IF;

END;
$$;


COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 005
-- =========================================================
