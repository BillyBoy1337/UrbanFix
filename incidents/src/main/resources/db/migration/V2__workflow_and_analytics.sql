CREATE TABLE report_decision (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_id uuid NOT NULL REFERENCES report(id),
    moderator_id uuid NOT NULL,
    status varchar(8) NOT NULL CHECK (status IN ('ACCEPTED','REJECTED')),
    reason varchar(500) NOT NULL,
    decided_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE complaint (
    id uuid PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incident(id),
    report_id uuid REFERENCES report(id),
    citizen_id uuid NOT NULL,
    reason varchar(500) NOT NULL,
    status varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','UPHELD','DISMISSED')),
    decision_reason varchar(500),
    moderator_id uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    decided_at timestamptz
);
CREATE INDEX complaint_queue_idx ON complaint(status, created_at);

CREATE TABLE notification (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transition_id bigint NOT NULL REFERENCES incident_transition(id),
    recipient_id uuid NOT NULL,
    read_at timestamptz,
    UNIQUE(transition_id, recipient_id)
);
CREATE INDEX notification_inbox_idx ON notification(recipient_id, id DESC);

CREATE TABLE priority_setting (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    severity integer NOT NULL CHECK (severity BETWEEN 0 AND 1000),
    reports integer NOT NULL CHECK (reports BETWEEN 0 AND 1000),
    age_per_day integer NOT NULL CHECK (age_per_day BETWEEN 0 AND 1000)
);
INSERT INTO priority_setting(severity, reports, age_per_day) VALUES (20, 2, 1);

CREATE TABLE priority_zone (
    zone varchar(40) PRIMARY KEY CHECK (zone = lower(zone)),
    weight integer NOT NULL CHECK (weight BETWEEN 0 AND 1000)
);

CREATE OR REPLACE VIEW incident_summary AS
SELECT i.*, count(r.id)::integer AS report_count,
       coalesce(max(CASE r.severity WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END), 0) AS severity_level,
       (SELECT count(*)::integer FROM confirmation c WHERE c.incident_id = i.id) AS confirmation_count,
       (s.severity * coalesce(max(CASE r.severity WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END), 0)
         + s.reports * count(r.id) + s.age_per_day * floor(greatest(0, extract(epoch FROM now() - i.created_at)) / 86400)
         + coalesce(z.weight, 0))::double precision AS priority
FROM incident i
LEFT JOIN report r ON r.incident_id = i.id AND r.status <> 'REJECTED'
CROSS JOIN priority_setting s
LEFT JOIN priority_zone z ON z.zone=lower(i.zone)
GROUP BY i.id, s.severity, s.reports, s.age_per_day, z.weight;

CREATE VIEW business_incident_summary AS
SELECT id, asset_name, fault_label, category, zone, state, created_at, resolved_at, report_count,
       confirmation_count, severity_level, priority
FROM incident_summary
WHERE NOT hidden;
