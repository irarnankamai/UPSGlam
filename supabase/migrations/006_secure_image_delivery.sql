
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 006_secure_image_delivery.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Entrega segura de imagenes procesadas
-- mediante el backend Java Spring WebFlux.
-- =========================================================

BEGIN;

-- =========================================================
-- 1. ELIMINAR POLITICAS DE LECTURA DIRECTA DE RESULTADOS
-- =========================================================

DROP POLICY IF EXISTS processed_select_own
ON storage.objects;

DROP POLICY IF EXISTS processed_select_published
ON storage.objects;

DROP POLICY IF EXISTS upsglam_restrict_authenticated_read
ON storage.objects;

-- =========================================================
-- 2. RESTRINGIR LA LECTURA DIRECTA DE RESULTADOS
-- =========================================================

-- Los usuarios autenticados no pueden descargar directamente
-- los objetos del bucket processed.
-- El backend autorizado sera responsable de su entrega.

CREATE POLICY upsglam_restrict_authenticated_read
ON storage.objects
AS RESTRICTIVE
FOR SELECT
TO authenticated
USING (
    bucket_id NOT IN (
        'originals',
        'processed'
    )

    OR

    (
        bucket_id = 'originals'

        AND (storage.foldername(name))[1] =
            (SELECT auth.uid())::TEXT

        AND EXISTS (
            SELECT 1
            FROM public.images i
            WHERE i.storage_path = name
            AND i.user_id = (SELECT auth.uid())
        )
    )
);

-- =========================================================
-- 3. ELIMINAR FUNCION ANTERIOR DE ACCESO PUBLICADO
-- =========================================================

DROP FUNCTION IF EXISTS
public.can_read_published_image(TEXT);

-- =========================================================
-- 4. FUNCION DE AUTORIZACION PARA EL BACKEND JAVA
-- =========================================================

-- p_user_id debe proceder exclusivamente de una identidad
-- autenticada y verificada por el backend.
--
-- Nunca debe utilizarse un identificador de usuario
-- proporcionado directamente por el cliente.
--
-- La funcion devuelve informacion solamente cuando:
-- 1. El procesamiento existe.
-- 2. Su estado es SUCCESS.
-- 3. El solicitante es propietario o existe una publicacion.
--
-- En cualquier otro caso devuelve cero registros.

CREATE OR REPLACE FUNCTION
public.authorize_processed_download(
    p_job_id UUID,
    p_user_id UUID
)
RETURNS TABLE (
    job_id UUID,
    owner_id UUID,
    storage_path TEXT,
    content_type TEXT,
    output_bytes BIGINT,
    output_sha256 TEXT,
    is_owner BOOLEAN,
    is_published BOOLEAN
)
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = ''
AS $$
    SELECT
        j.id,
        j.user_id,
        j.output_path,
        'image/png'::TEXT,
        j.output_bytes,
        j.output_sha256::TEXT,

        (j.user_id = p_user_id),

        EXISTS (
            SELECT 1
            FROM public.posts p
            WHERE p.job_id = j.id
            AND p.user_id = j.user_id
        )

    FROM public.processing_jobs j

    WHERE j.id = p_job_id

    AND p_user_id IS NOT NULL

    AND j.status = 'SUCCESS'

    AND j.output_path IS NOT NULL

    AND j.output_bytes IS NOT NULL

    AND j.output_sha256 IS NOT NULL

    AND EXISTS (
        SELECT 1
        FROM public.profiles u
        WHERE u.id = p_user_id
    )

    AND (
        j.user_id = p_user_id

        OR

        EXISTS (
            SELECT 1
            FROM public.posts p
            WHERE p.job_id = j.id
            AND p.user_id = j.user_id
        )
    );
$$;

-- =========================================================
-- 5. RESTRINGIR EJECUCION DE LA FUNCION
-- =========================================================

REVOKE ALL
ON FUNCTION public.authorize_processed_download(UUID, UUID)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE
ON FUNCTION public.authorize_processed_download(UUID, UUID)
TO service_role;

-- =========================================================
-- 6. DOCUMENTACION DE SEGURIDAD
-- =========================================================

COMMENT ON FUNCTION
public.authorize_processed_download(UUID, UUID)
IS
'Autoriza la descarga de resultados CUDA exclusivamente
desde el backend. El solicitante debe ser propietario
o el resultado debe estar publicado.';

COMMENT ON POLICY upsglam_restrict_authenticated_read
ON storage.objects
IS
'Impide el acceso directo de clientes al bucket processed
y conserva la lectura de originales del propietario.';

COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 006
-- =========================================================
