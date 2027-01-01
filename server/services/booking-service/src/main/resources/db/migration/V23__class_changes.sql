-- Tells other services that a period they follow changed: its status, its dates or the time and status of a lesson. The event only names the
-- period; whoever listens reads it again (InternalServicesController.classView), so late and repeated events do no harm. A trigger and not
-- Java, because about thirty statements change these rows. At most one event per period and transaction. The key has a prefix, so that the
-- other events of the period, keyed by its id, can still be told apart.
CREATE FUNCTION class_changed(plan uuid) RETURNS void LANGUAGE sql AS $$
    INSERT INTO outbox (id, topic, event_key, body)
    SELECT e.id, 'booking.classes', 'class:' || plan, jsonb_build_object('eventId', e.id, 'type', 'ClassChanged', 'occurredAt', app_now(),
           'payload', jsonb_build_object('planId', plan))::text
    FROM (SELECT gen_random_uuid() AS id) e
    WHERE EXISTS (SELECT 1 FROM plans p WHERE p.id = plan
                  AND p.status IN ('CONFIRMED', 'HOAN_TAT_NGHIA_VU', 'KET_THUC_CO_HOAN_MOT_PHAN', 'HET_KY_CON_NGHIA_VU'))
      AND NOT EXISTS (SELECT 1 FROM outbox o WHERE o.event_key = 'class:' || plan AND o.sent_at IS NULL AND o.xmin = pg_current_xact_id()::xid)
$$;

CREATE FUNCTION session_class_changed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM class_changed(NEW.plan_id);
    RETURN NULL;
END $$;

CREATE FUNCTION plan_class_changed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM class_changed(NEW.id);
    RETURN NULL;
END $$;

CREATE TRIGGER sessions_class_added AFTER INSERT ON sessions FOR EACH ROW WHEN (NEW.plan_id IS NOT NULL) EXECUTE FUNCTION session_class_changed();
CREATE TRIGGER sessions_class_changed AFTER UPDATE OF status, start_at, end_at ON sessions FOR EACH ROW
    WHEN (NEW.plan_id IS NOT NULL AND (OLD.status, OLD.start_at, OLD.end_at) IS DISTINCT FROM (NEW.status, NEW.start_at, NEW.end_at))
    EXECUTE FUNCTION session_class_changed();
CREATE TRIGGER plans_class_changed AFTER UPDATE OF status, start_date, end_date, closed_at ON plans FOR EACH ROW
    WHEN ((OLD.status, OLD.start_date, OLD.end_date, OLD.closed_at) IS DISTINCT FROM (NEW.status, NEW.start_date, NEW.end_date, NEW.closed_at))
    EXECUTE FUNCTION plan_class_changed();

-- The periods agreed before this version.
SELECT class_changed(id) FROM plans;
