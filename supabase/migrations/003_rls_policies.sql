
-- =========================================================
-- PROYECTO: UPSGlam
-- MIGRACION: 003_rls_policies.sql
-- MOTOR: PostgreSQL / Supabase
-- DESCRIPCION: Permisos y politicas de seguridad RLS
-- =========================================================

BEGIN;

-- =========================================================
-- 1. REVOCAR PERMISOS GENERALES
-- =========================================================

REVOKE ALL PRIVILEGES ON TABLE
    public.profiles,
    public.images,
    public.processing_jobs,
    public.posts,
    public.likes,
    public.comments
FROM PUBLIC, anon, authenticated;


-- =========================================================
-- 2. PERMISOS PARA USUARIOS AUTENTICADOS
-- =========================================================

GRANT USAGE ON SCHEMA public
TO authenticated;

-- Perfiles

GRANT SELECT
ON public.profiles
TO authenticated;

GRANT UPDATE (
    display_name,
    bio,
    avatar_path
)
ON public.profiles
TO authenticated;


-- Imagenes originales: solo lectura del propietario

GRANT SELECT
ON public.images
TO authenticated;


-- Historial CUDA: solo lectura del propietario

GRANT SELECT
ON public.processing_jobs
TO authenticated;


-- Publicaciones

GRANT SELECT, DELETE
ON public.posts
TO authenticated;

GRANT INSERT (
    user_id,
    job_id,
    caption
)
ON public.posts
TO authenticated;

GRANT UPDATE (caption)
ON public.posts
TO authenticated;


-- Likes

GRANT SELECT, DELETE
ON public.likes
TO authenticated;

GRANT INSERT (
    post_id,
    user_id
)
ON public.likes
TO authenticated;


-- Comentarios

GRANT SELECT, DELETE
ON public.comments
TO authenticated;

GRANT INSERT (
    post_id,
    user_id,
    content
)
ON public.comments
TO authenticated;

GRANT UPDATE (content)
ON public.comments
TO authenticated;


-- =========================================================
-- 3. PERMISOS DEL BACKEND AUTORIZADO
-- =========================================================

GRANT USAGE ON SCHEMA public
TO service_role;

GRANT SELECT, INSERT, UPDATE, DELETE
ON TABLE
    public.profiles,
    public.images,
    public.processing_jobs,
    public.posts,
    public.likes,
    public.comments
TO service_role;


-- =========================================================
-- 4. POLITICAS PARA PROFILES
-- =========================================================

CREATE POLICY profiles_select_authenticated
ON public.profiles
FOR SELECT
TO authenticated
USING (true);


CREATE POLICY profiles_update_own
ON public.profiles
FOR UPDATE
TO authenticated
USING (
    id = (SELECT auth.uid())
)
WITH CHECK (
    id = (SELECT auth.uid())
);


-- =========================================================
-- 5. POLITICAS PARA IMAGES
-- =========================================================

CREATE POLICY images_select_own
ON public.images
FOR SELECT
TO authenticated
USING (
    user_id = (SELECT auth.uid())
);


-- =========================================================
-- 6. POLITICAS PARA PROCESSING_JOBS
-- =========================================================

CREATE POLICY jobs_select_own
ON public.processing_jobs
FOR SELECT
TO authenticated
USING (
    user_id = (SELECT auth.uid())
);


-- =========================================================
-- 7. POLITICAS PARA POSTS
-- =========================================================

CREATE POLICY posts_select_authenticated
ON public.posts
FOR SELECT
TO authenticated
USING (true);


CREATE POLICY posts_insert_own
ON public.posts
FOR INSERT
TO authenticated
WITH CHECK (
    user_id = (SELECT auth.uid())

    AND EXISTS (
        SELECT 1
        FROM public.processing_jobs j
        WHERE j.id = job_id
        AND j.user_id = (SELECT auth.uid())
        AND j.status = 'SUCCESS'
        AND j.output_path IS NOT NULL
    )
);


CREATE POLICY posts_update_own
ON public.posts
FOR UPDATE
TO authenticated
USING (
    user_id = (SELECT auth.uid())
)
WITH CHECK (
    user_id = (SELECT auth.uid())
);


CREATE POLICY posts_delete_own
ON public.posts
FOR DELETE
TO authenticated
USING (
    user_id = (SELECT auth.uid())
);


-- =========================================================
-- 8. POLITICAS PARA LIKES
-- =========================================================

CREATE POLICY likes_select_authenticated
ON public.likes
FOR SELECT
TO authenticated
USING (true);


CREATE POLICY likes_insert_own
ON public.likes
FOR INSERT
TO authenticated
WITH CHECK (
    user_id = (SELECT auth.uid())

    AND EXISTS (
        SELECT 1
        FROM public.posts p
        WHERE p.id = post_id
    )
);


CREATE POLICY likes_delete_own
ON public.likes
FOR DELETE
TO authenticated
USING (
    user_id = (SELECT auth.uid())
);


-- =========================================================
-- 9. POLITICAS PARA COMMENTS
-- =========================================================

CREATE POLICY comments_select_authenticated
ON public.comments
FOR SELECT
TO authenticated
USING (true);


CREATE POLICY comments_insert_own
ON public.comments
FOR INSERT
TO authenticated
WITH CHECK (
    user_id = (SELECT auth.uid())

    AND EXISTS (
        SELECT 1
        FROM public.posts p
        WHERE p.id = post_id
    )
);


CREATE POLICY comments_update_own
ON public.comments
FOR UPDATE
TO authenticated
USING (
    user_id = (SELECT auth.uid())
)
WITH CHECK (
    user_id = (SELECT auth.uid())
);


CREATE POLICY comments_delete_own
ON public.comments
FOR DELETE
TO authenticated
USING (
    user_id = (SELECT auth.uid())
);


COMMIT;

-- =========================================================
-- FIN DE LA MIGRACION 003
-- =========================================================
