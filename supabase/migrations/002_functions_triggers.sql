
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 002_functions_triggers.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Funciones y triggers de integridad
-- =========================================================

BEGIN;

-- =========================================================
-- 1. ACTUALIZACION AUTOMATICA DE FECHAS
-- =========================================================

CREATE OR REPLACE FUNCTION public.set_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN
    NEW.updated_at := NOW();

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_profiles_updated_at
BEFORE UPDATE ON public.profiles
FOR EACH ROW
EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER trg_posts_updated_at
BEFORE UPDATE ON public.posts
FOR EACH ROW
EXECUTE FUNCTION public.set_updated_at();

CREATE TRIGGER trg_comments_updated_at
BEFORE UPDATE ON public.comments
FOR EACH ROW
EXECUTE FUNCTION public.set_updated_at();


-- =========================================================
-- 2. CREACION AUTOMATICA DEL PERFIL
-- =========================================================

CREATE OR REPLACE FUNCTION public.handle_new_user()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    profile_name TEXT;
BEGIN

    profile_name := COALESCE(
        NULLIF(
            BTRIM(
                NEW.raw_user_meta_data ->> 'display_name'
            ),
            ''
        ),
        NULLIF(
            BTRIM(
                NEW.raw_user_meta_data ->> 'full_name'
            ),
            ''
        ),
        'Usuario UPSGlam'
    );

    INSERT INTO public.profiles (
        id,
        display_name
    )
    VALUES (
        NEW.id,
        LEFT(profile_name, 80)
    )
    ON CONFLICT (id) DO NOTHING;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_auth_user_created
AFTER INSERT ON auth.users
FOR EACH ROW
EXECUTE FUNCTION public.handle_new_user();


-- =========================================================
-- 3. PERFILES DE USUARIOS PREEXISTENTES
-- =========================================================

INSERT INTO public.profiles (
    id,
    display_name
)
SELECT
    id,
    LEFT(
        COALESCE(
            NULLIF(
                BTRIM(
                    raw_user_meta_data ->> 'display_name'
                ),
                ''
            ),
            NULLIF(
                BTRIM(
                    raw_user_meta_data ->> 'full_name'
                ),
                ''
            ),
            'Usuario UPSGlam'
        ),
        80
    )
FROM auth.users
ON CONFLICT (id) DO NOTHING;


-- =========================================================
-- 4. VALIDACION DE PUBLICACIONES
-- =========================================================

CREATE OR REPLACE FUNCTION public.validate_post_job()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
DECLARE
    job_status TEXT;
    job_output TEXT;
BEGIN

    SELECT
        status,
        output_path
    INTO
        job_status,
        job_output
    FROM public.processing_jobs
    WHERE id = NEW.job_id
    AND user_id = NEW.user_id;

    IF NOT FOUND THEN

        RAISE EXCEPTION
            'El procesamiento no existe o no pertenece al usuario'
        USING ERRCODE = '23514';

    END IF;

    IF job_status <> 'SUCCESS' THEN

        RAISE EXCEPTION
            'Solo se pueden publicar procesamientos exitosos'
        USING ERRCODE = '23514';

    END IF;

    IF job_output IS NULL
       OR BTRIM(job_output) = '' THEN

        RAISE EXCEPTION
            'El procesamiento no tiene una imagen de salida'
        USING ERRCODE = '23514';

    END IF;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_validate_post_job
BEFORE INSERT OR UPDATE OF job_id, user_id
ON public.posts
FOR EACH ROW
EXECUTE FUNCTION public.validate_post_job();


-- =========================================================
-- 5. CONTROL DE ESTADOS DEL PROCESAMIENTO
-- =========================================================

CREATE OR REPLACE FUNCTION public.validate_job_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = ''
AS $$
BEGIN

    -- Un nuevo procesamiento comienza como PENDING.

    IF TG_OP = 'INSERT' THEN

        IF NEW.status <> 'PENDING' THEN

            RAISE EXCEPTION
                'Un procesamiento nuevo debe iniciar como PENDING'
            USING ERRCODE = '23514';

        END IF;

        IF NEW.started_at IS NOT NULL
           OR NEW.finished_at IS NOT NULL THEN

            RAISE EXCEPTION
                'Un procesamiento pendiente no puede tener fechas de ejecucion'
            USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;


    -- Proteger los identificadores del procesamiento.

    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.filter IS DISTINCT FROM OLD.filter
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN

        RAISE EXCEPTION
            'No se permite modificar la identidad del procesamiento'
        USING ERRCODE = '23514';

    END IF;


    -- Una imagen asignada no puede ser reemplazada.

    IF OLD.image_id IS NOT NULL
       AND NEW.image_id IS DISTINCT FROM OLD.image_id THEN

        RAISE EXCEPTION
            'No se permite reemplazar la imagen del procesamiento'
        USING ERRCODE = '23514';

    END IF;


    -- Los estados terminales son inmutables.

    IF OLD.status IN (
        'SUCCESS',
        'FAILED',
        'REJECTED'
    ) THEN

        IF NEW IS DISTINCT FROM OLD THEN

            RAISE EXCEPTION
                'No se permite modificar un procesamiento finalizado'
            USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;


    -- Validar las transiciones permitidas.

    IF NEW.status IS DISTINCT FROM OLD.status THEN

        IF NOT (

            (
                OLD.status = 'PENDING'
                AND NEW.status IN (
                    'PROCESSING',
                    'FAILED',
                    'REJECTED'
                )
            )

            OR

            (
                OLD.status = 'PROCESSING'
                AND NEW.status IN (
                    'SUCCESS',
                    'FAILED',
                    'REJECTED'
                )
            )

        ) THEN

            RAISE EXCEPTION
                'Transicion de estado no permitida: % -> %',
                OLD.status,
                NEW.status
            USING ERRCODE = '23514';

        END IF;

    END IF;


    -- Registrar el inicio del procesamiento.

    IF NEW.status = 'PROCESSING' THEN

        NEW.started_at := COALESCE(
            OLD.started_at,
            NEW.started_at,
            NOW()
        );

    END IF;


    -- Conservar la fecha original de inicio.

    IF OLD.started_at IS NOT NULL THEN

        NEW.started_at := OLD.started_at;

    END IF;


    -- Registrar la finalizacion del procesamiento.

    IF NEW.status IN (
        'SUCCESS',
        'FAILED',
        'REJECTED'
    ) THEN

        NEW.finished_at := COALESCE(
            NEW.finished_at,
            NOW()
        );

    ELSE

        NEW.finished_at := NULL;

    END IF;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_validate_job_transition
BEFORE INSERT OR UPDATE
ON public.processing_jobs
FOR EACH ROW
EXECUTE FUNCTION public.validate_job_transition();


-- =========================================================
-- 6. RESTRINGIR EJECUCION DIRECTA DE FUNCIONES
-- =========================================================

REVOKE EXECUTE
ON FUNCTION public.handle_new_user()
FROM PUBLIC, anon, authenticated;

REVOKE EXECUTE
ON FUNCTION public.set_updated_at()
FROM PUBLIC, anon, authenticated;

REVOKE EXECUTE
ON FUNCTION public.validate_post_job()
FROM PUBLIC, anon, authenticated;

REVOKE EXECUTE
ON FUNCTION public.validate_job_transition()
FROM PUBLIC, anon, authenticated;


COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 002
-- =========================================================
