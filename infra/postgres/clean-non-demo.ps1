# Resets to the demo seed: keeps the demo accounts (ids 00000000-0000-0000-0000-*: admin, CSKH, tutor1..tutor57,
# learner1/2) with their seeded profiles, availability and the seed plan; deletes every other account and all activity
# (plans, sessions, cases, reviews, exams, tickets, chats, notices), and puts the demo clock back to real time. Run from infra/:  powershell -File postgres/clean-non-demo.ps1
# Needs the stack running (postgres container). Irreversible. The admin page /admin/demo (reset button) does the same
# through the services; both run each service's src/main/resources/demo/reset.sql.
# Demo clock (spec 2026-12-10): only forward in the app, so going back to real time is part of the reset.
$clock = "UPDATE demo_clock SET shift = interval '0';"

function Run($db, $sql) {
  Write-Host "== $db"
  $sql | docker compose --env-file ../.env exec -T postgres psql -U postgres -d $db -v ON_ERROR_STOP=1 -1 -q
  if ($LASTEXITCODE -ne 0) { throw "clean failed on $db" }
}

function Reset($service, $db, $extra) {
  $file = Join-Path $PSScriptRoot "../../server/services/$service/src/main/resources/demo/reset.sql"
  Run $db ((Get-Content -Raw -Encoding UTF8 $file) + "`n" + $extra)
}

Reset identity-service account_db ""
Reset tutor-service tutor_db $clock
Reset booking-service learning_db $clock
Reset payment-service payment_db $clock
Reset notification-service notification_db $clock
Reset assessment-service assessment_db $clock
Reset care-service care_db $clock
Run ai_db "DELETE FROM chat_turns; DELETE FROM ai_operations; DELETE FROM ai_usage;"
# Mock escrow partner: its charges and orders go with the platform's, its clock back to real time.
Run partner_db "DELETE FROM commands; DELETE FROM charges; UPDATE demo_clock SET shift_ms = 0;"
