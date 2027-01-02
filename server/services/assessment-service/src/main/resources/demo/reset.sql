-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plan
-- 10000000-0000-0000-0000-000000000001, the sample questions 20000000-0000-0000-0000-*. The topic catalogue is kept.
-- Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM answer_explanations;
DELETE FROM score_changes;
DELETE FROM score_reviews;
DELETE FROM attempt_events;
DELETE FROM attempt_times;
DELETE FROM attempt_items;
DELETE FROM attempts;
DELETE FROM exam_variants;
DELETE FROM exam_questions;
DELETE FROM exams;
DELETE FROM ai_proposals;
DELETE FROM ai_tasks;
DELETE FROM mistake_analyses;
DELETE FROM learning_reports;
DELETE FROM mistake_notes;
DELETE FROM review_settings;
DELETE FROM practice_questions;
DELETE FROM practice_sessions;
DELETE FROM exam_imports; -- its readings and questions go with it
DELETE FROM draft_versions;
DELETE FROM draft_questions;
DELETE FROM exam_drafts;
DELETE FROM questions WHERE id::text NOT LIKE '20000000-0000-0000-0000-%';
DELETE FROM homework_comment_reads;
DELETE FROM homework_comments;
UPDATE submissions SET redo_id = NULL;
DELETE FROM redo_requests;
DELETE FROM grade_drafts;
DELETE FROM grade_versions;
DELETE FROM submissions;
DELETE FROM homework; -- its versions, drafts, events and reminders go with it
DELETE FROM material_views;
DELETE FROM material_shares;
DELETE FROM session_lessons;
DELETE FROM item_versions;
DELETE FROM library_items;
DELETE FROM library_folders;
DELETE FROM file_uses;
DELETE FROM files;
DELETE FROM file_quotas;
DELETE FROM class_plans WHERE plan_id::text NOT LIKE '10000000-0000-0000-0000-%'; -- its lessons go with it; ClassEvents.reset reads the rest again
DELETE FROM outbox;
