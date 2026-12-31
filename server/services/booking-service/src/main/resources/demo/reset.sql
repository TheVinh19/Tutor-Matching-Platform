-- Demo reset (profile demo): back to the demo seed. Demo accounts use ids 00000000-0000-0000-0000-*, the seed plans
-- 10000000-0000-0000-0000-*. Run by POST .../internal/demo/reset and by infra/postgres/clean-non-demo.ps1.
DELETE FROM contact_views;
DELETE FROM deadline_notices;
DELETE FROM session_checks;
DELETE FROM case_contacts;
DELETE FROM case_evidence;
DELETE FROM case_events;
DELETE FROM case_tickets;
DELETE FROM learner_strikes;
DELETE FROM strike_proposals;
DELETE FROM cases;
DELETE FROM incident_reminders;
DELETE FROM session_incidents;
DELETE FROM money_outcomes;
DELETE FROM session_offer_windows;
DELETE FROM slot_change_items;
DELETE FROM place_change_items;
DELETE FROM place_changes;
DELETE FROM slot_changes;
UPDATE sessions SET place_id = NULL WHERE place_id IS NOT NULL;
UPDATE plans SET place_id = NULL WHERE place_id IS NOT NULL;
DELETE FROM study_places;
DELETE FROM sessions WHERE plan_id::text NOT LIKE '10000000-0000-0000-0000-%';
DELETE FROM plan_preferred_slots WHERE plan_id::text NOT LIKE '10000000-0000-0000-0000-%';
DELETE FROM plans WHERE id::text NOT LIKE '10000000-0000-0000-0000-%';
DELETE FROM availability_slots WHERE tutor_id::text NOT LIKE '00000000-0000-0000-0000-%';
DELETE FROM outbox;
DELETE FROM processed_events;
