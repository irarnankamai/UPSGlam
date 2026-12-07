
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 004_storage.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Almacenamiento seguro de imagenes
-- =========================================================

BEGIN;

-- =========================================================
-- 1. BUCKET DE IMAGENES ORIGINALES
-- =========================================================

INSERT INTO storage.buckets (
    id,
    name,
    public,
    file_size_limit,
    allowed_mime_types
)
VALUES (
    'originals',
    'originals',
    false,
    20971520,
    ARRAY[
        'image/jpeg',
        'image/png'
    ]::TEXT[]
);


-- =========================================================
-- 2. BUCKET DE IMAGENES PROCESADAS
-- =========================================================

INSERT INTO storage.buckets (
    id,
    name,
    public,
    file_size_limit,
    allowed_mime_types
)
VALUES (
    'processed',
    'processed',
    false,
    52428800,
    ARRAY[
        'image/png'
    ]::TEXT[]
);


-- =========================================================
-- 3. VALIDAR RUTAS DE IMAGENES ORIGINALES
-- =========================================================

ALTER TABLE public.images
ADD CONSTRAINT images_storage_path_check
CHECK (
    storage_path =
        user_id::TEXT || '/' ||
        id::TEXT || '/' ||
        CASE
            WHEN content_type = 'image/jpeg'
                THEN 'original.jpg'
            WHEN content_type = 'image/png'
                THEN 'original.png'
        END
);


-- =========================================================
-- 4. VALIDAR RUTAS DE IMAGENES PROCESADAS
-- =========================================================

ALTER TABLE public.processing_jobs
ADD CONSTRAINT jobs_output_path_check
CHECK (
    output_path IS NULL
    OR
    output_path =
        user_id::TEXT || '/' ||
        id::TEXT || '/result.png'
);

ALTER TABLE public.processing_jobs
ADD CONSTRAINT jobs_output_max_size_check
CHECK (
    output_bytes IS NULL
    OR
    output_bytes BETWEEN 1 AND 52428800
);


-- =========================================================
-- 5. FUNCION DE AUTORIZACION PARA IMAGENES PUBLICADAS
-- =========================================================

CREATE OR REPLACE FUNCTION
public.can_read_published_image(object_path TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
    SELECT
        auth.uid() IS NOT NULL
        AND EXISTS (
            SELECT 1
            FROM public.posts p
            INNER JOIN public.processing_jobs j
                ON j.id = p.job_id
                AND j.user_id = p.user_id
            WHERE j.output_path = object_path
            AND j.status = 'SUCCESS'
        );
$$;


-- Restringir la ejecucion de la funcion.

REVOKE ALL
ON FUNCTION public.can_read_published_image(TEXT)
FROM PUBLIC, anon, authenticated;

GRANT EXECUTE
ON FUNCTION public.can_read_published_image(TEXT)
TO authenticated;


-- =========================================================
-- 6. POLITICA DE LECTURA DE IMAGENES ORIGINALES
-- =========================================================

CREATE POLICY originals_select_own
ON storage.objects
FOR SELECT
TO authenticated
USING (
    bucket_id = 'originals'

    AND (storage.foldername(name))[1] =
        (SELECT auth.uid())::TEXT

    AND EXISTS (
        SELECT 1
        FROM public.images i
        WHERE i.storage_path = name
        AND i.user_id = (SELECT auth.uid())
    )
);


-- =========================================================
-- 7. LECTURA DE IMAGENES PROCESADAS PROPIAS
-- =========================================================

CREATE POLICY processed_select_own
ON storage.objects
FOR SELECT
TO authenticated
USING (
    bucket_id = 'processed'

    AND (storage.foldername(name))[1] =
        (SELECT auth.uid())::TEXT

    AND EXISTS (
        SELECT 1
        FROM public.processing_jobs j
        WHERE j.output_path = name
        AND j.user_id = (SELECT auth.uid())
        AND j.status = 'SUCCESS'
    )
);


-- =========================================================
-- 8. LECTURA DE IMAGENES PROCESADAS PUBLICADAS
-- =========================================================

CREATE POLICY processed_select_published
ON storage.objects
FOR SELECT
TO authenticated
USING (
    bucket_id = 'processed'

    AND public.can_read_published_image(name)
);


-- =========================================================
-- 9. PROTECCION ADICIONAL CONTRA ESCRITURAS DIRECTAS
-- =========================================================

-- Las politicas restrictivas impiden que los clientes
-- escriban en los buckets de UPSGlam, incluso si existe
-- otra politica permisiva de escritura.

CREATE POLICY upsglam_deny_client_insert
ON storage.objects
AS RESTRICTIVE
FOR INSERT
TO anon, authenticated
WITH CHECK (
    bucket_id NOT IN (
        'originals',
        'processed'
    )
);


CREATE POLICY upsglam_deny_client_update
ON storage.objects
AS RESTRICTIVE
FOR UPDATE
TO anon, authenticated
USING (
    bucket_id NOT IN (
        'originals',
        'processed'
    )
)
WITH CHECK (
    bucket_id NOT IN (
        'originals',
        'processed'
    )
);


CREATE POLICY upsglam_deny_client_delete
ON storage.objects
AS RESTRICTIVE
FOR DELETE
TO anon, authenticated
USING (
    bucket_id NOT IN (
        'originals',
        'processed'
    )
);


-- =========================================================
-- 10. PROTECCION ADICIONAL DE LECTURA
-- =========================================================

CREATE POLICY upsglam_deny_anonymous_read
ON storage.objects
AS RESTRICTIVE
FOR SELECT
TO anon
USING (
    bucket_id NOT IN (
        'originals',
        'processed'
    )
);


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

    OR

    (
        bucket_id = 'processed'

        AND (

            (
                (storage.foldername(name))[1] =
                    (SELECT auth.uid())::TEXT

                AND EXISTS (
                    SELECT 1
                    FROM public.processing_jobs j
                    WHERE j.output_path = name
                    AND j.user_id = (SELECT auth.uid())
                    AND j.status = 'SUCCESS'
                )
            )

            OR

            public.can_read_published_image(name)

        )
    )
);


COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 004
-- =========================================================
