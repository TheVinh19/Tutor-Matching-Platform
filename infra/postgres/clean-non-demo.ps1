# Resets to the demo seed: keeps the demo accounts (ids 00000000-0000-0000-0000-*: admin, CSKH, tutor1..tutor17,
# learner1/2) with their seeded profiles, availability and the seed plan; deletes every other account and all activity
# (plans, sessions, cases, reviews, exams, tickets, chats, notices), and puts the demo clock back to real time. Run from infra/:  powershell -File postgres/clean-non-demo.ps1
# Needs the stack running (postgres container). Irreversible.
$demo = "LIKE '00000000-0000-0000-0000-%'"
$notDemo = "NOT LIKE '00000000-0000-0000-0000-%'"
$seedPlan = "'10000000-0000-0000-0000-000000000001'"
# Demo clock (spec 2026-12-10): only forward in the app, so going back to real time is part of the reset.
$clock = "UPDATE demo_clock SET shift = interval '0';"

function Run($db, $sql) {
  Write-Host "== $db"
  docker compose --env-file ../.env exec -T postgres psql -U postgres -d $db -v ON_ERROR_STOP=1 -c $sql
  if ($LASTEXITCODE -ne 0) { throw "clean failed on $db" }
}

Run account_db "DELETE FROM accounts WHERE id::text $notDemo; UPDATE accounts SET status = 'ACTIVE';"
Run tutor_db ("DELETE FROM review_moderation WHERE review_id IN (SELECT id FROM reviews WHERE plan_id <> $seedPlan);" +
  " DELETE FROM reviews WHERE plan_id <> $seedPlan;" +
  " DELETE FROM exp_ledger WHERE NOT (tutor_id::text $demo AND source_key = 'initial');" +
  " DELETE FROM tutor_stats; DELETE FROM rank_decisions;" +
  " DELETE FROM tutor_profiles WHERE account_id::text $notDemo; $clock")
Run learning_db ("DELETE FROM contact_views; DELETE FROM case_contacts; DELETE FROM case_evidence; DELETE FROM case_events;" +
  " DELETE FROM learner_strikes; DELETE FROM strike_proposals; DELETE FROM cases;" +
  " DELETE FROM session_offer_windows; DELETE FROM slot_changes;" +
  " DELETE FROM sessions WHERE plan_id <> $seedPlan; DELETE FROM plan_preferred_slots WHERE plan_id <> $seedPlan;" +
  " DELETE FROM plans WHERE id <> $seedPlan;" +
  " DELETE FROM availability_slots WHERE tutor_id::text $notDemo; $clock")
Run notification_db "DELETE FROM notifications WHERE recipient_id::text $notDemo OR (ref_id IS NOT NULL AND ref_id <> $seedPlan); $clock"
Run assessment_db "DELETE FROM attempt_items; DELETE FROM attempts; DELETE FROM exams; DELETE FROM questions; $clock"
# FAQ seed rows (V2/V3) use ids 10000000-0000-0000-0000-*.
Run care_db ("DELETE FROM ticket_messages; DELETE FROM faq_gaps; DELETE FROM care_tier_history; DELETE FROM care_tiers;" +
  " DELETE FROM care_tasks; DELETE FROM care_contacts; DELETE FROM contact_views;" +
  " DELETE FROM faqs WHERE id::text NOT LIKE '10000000-0000-0000-0000-%'; DELETE FROM tickets; $clock")
Run ai_db "DELETE FROM chat_turns;"
