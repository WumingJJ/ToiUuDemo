-- Index toi uu, CHI tao o schema opt.
-- 1) Composite theo dung cach doc: lich su tap cua 1 nguoi, moi nhat truoc
CREATE INDEX ix_sessions_user_history ON opt.workout_sessions (user_id, scheduled_date DESC, started_at DESC, id DESC);
-- 2) Partial: chi cac buoi "planned" (lich sap toi) (khoang 1/10 bang)
CREATE INDEX ix_sessions_planned ON opt.workout_sessions (user_id, scheduled_date, id) WHERE status = 'planned';
-- 3) FK phia bang con (Postgres khong tu tao): xoa 1 set phai tim dong con de SET NULL
CREATE INDEX ix_sets_session ON opt.session_sets (session_id);
CREATE INDEX ix_pr_set ON opt.personal_records (set_id) WHERE set_id IS NOT NULL;
CREATE INDEX ix_feedback_set ON opt.set_feedback (set_id) WHERE set_id IS NOT NULL;
-- 4) Tim chuoi con khong dau: trigram GIN tren cot da chuan hoa
CREATE INDEX ix_foods_name_trgm ON opt.foods USING gin (name_norm gin_trgm_ops);
