-- Phan dung chung: extension, ham chuan hoa tieng Viet, bang danh muc cho Lazy loading / Pagination / Pooling
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- unaccent() chi STABLE nen khong dung duoc trong cot sinh tu dong / index.
-- Boc lai voi tu dien co dinh -> IMMUTABLE. Hai bo bang bl/opt dung chung ham nay.
CREATE OR REPLACE FUNCTION public.vn_norm(t text) RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT AS $$
  SELECT btrim(regexp_replace(lower(public.unaccent('public.unaccent'::regdictionary, t)), '\s+', ' ', 'g'))
$$;

DROP TABLE IF EXISTS public.pool_chat_log;
DROP TABLE IF EXISTS public.catalog_items;
CREATE TABLE public.catalog_items (
  id          int PRIMARY KEY,
  name        text NOT NULL,
  name_norm   text GENERATED ALWAYS AS (public.vn_norm(name)) STORED,
  category    text NOT NULL,
  kcal        int  NOT NULL,
  protein_g   numeric(5,1) NOT NULL,
  image_no    int  NOT NULL,
  description text NOT NULL
);
CREATE TABLE public.pool_chat_log (
  id      bigserial PRIMARY KEY,
  run_id  text NOT NULL,
  req_no  int  NOT NULL,
  answer  text NOT NULL,
  UNIQUE (run_id, req_no)
);
