-- Schema nghiep vu dung cho ca hai bo bang. {s} = bl (baseline) hoac opt (optimized).
-- Hai bo co cung khoa chinh, UNIQUE, CHECK, FK. Index toi uu chi them o 20_index_opt.sql.
DROP SCHEMA IF EXISTS {s} CASCADE;
CREATE SCHEMA {s};
CREATE TABLE {s}.users (
  id    int PRIMARY KEY,
  email text NOT NULL UNIQUE,
  name  text NOT NULL
);
CREATE TABLE {s}.workout_sessions (
  id             int PRIMARY KEY,
  user_id        int NOT NULL REFERENCES {s}.users(id),
  status         text NOT NULL CHECK (status IN ('planned','in_progress','completed','skipped')),
  scheduled_date date NOT NULL,
  started_at     timestamptz,
  title          text NOT NULL
);
CREATE TABLE {s}.session_sets (
  id          int PRIMARY KEY,
  session_id  int NOT NULL REFERENCES {s}.workout_sessions(id) ON DELETE CASCADE,
  exercise_no int NOT NULL,
  reps        int NOT NULL CHECK (reps > 0),
  weight_kg   numeric(6,2) NOT NULL
);
-- Hai bang con tro toi session_sets, ON DELETE SET NULL nhu Bodify
CREATE TABLE {s}.personal_records (
  id      int PRIMARY KEY,
  user_id int NOT NULL REFERENCES {s}.users(id),
  set_id  int REFERENCES {s}.session_sets(id) ON DELETE SET NULL,
  kind    text NOT NULL,
  value   numeric(8,2) NOT NULL
);
CREATE TABLE {s}.set_feedback (
  id     int PRIMARY KEY,
  set_id int REFERENCES {s}.session_sets(id) ON DELETE SET NULL,
  score  int NOT NULL,
  note   text NOT NULL
);
CREATE TABLE {s}.foods (
  id        int PRIMARY KEY,
  name      text NOT NULL,
  name_norm text GENERATED ALWAYS AS (public.vn_norm(name)) STORED,
  kcal      int NOT NULL
);
