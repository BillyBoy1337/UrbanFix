CREATE TABLE incident (
    id uuid PRIMARY KEY,
    asset_id uuid NOT NULL,
    operator_id uuid NOT NULL,
    team_id uuid,
    asset_name varchar(100) NOT NULL,
    category varchar(32) NOT NULL,
    fault_code varchar(32) NOT NULL,
    fault_label varchar(100) NOT NULL,
    zone varchar(40) NOT NULL,
    latitude double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    state varchar(16) NOT NULL CHECK (state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS','RESOLVED','CLOSED','REJECTED')),
    created_at timestamptz NOT NULL,
    resolved_at timestamptz,
    resolution_batch uuid,
    resolution_photo uuid,
    hidden boolean NOT NULL DEFAULT false
);

CREATE INDEX incident_grouping_idx ON incident(operator_id, category, fault_code, created_at)
    WHERE state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS');
CREATE INDEX incident_team_idx ON incident(team_id);
CREATE INDEX incident_zone_idx ON incident(zone);

CREATE TABLE report (
    id uuid PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incident(id),
    reporter_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    submission_key uuid NOT NULL,
    fingerprint varchar(64) NOT NULL,
    batch_id uuid NOT NULL UNIQUE,
    comment varchar(1000) NOT NULL,
    severity varchar(8) NOT NULL CHECK (severity IN ('LOW','MEDIUM','HIGH')),
    status varchar(8) NOT NULL CHECK (status IN ('PENDING','ACCEPTED','REJECTED')),
    latitude double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    created_at timestamptz NOT NULL,
    UNIQUE (reporter_id, submission_key)
);

CREATE INDEX report_incident_idx ON report(incident_id);
CREATE INDEX report_reporter_idx ON report(reporter_id);

CREATE TABLE report_photo (
    photo_id uuid PRIMARY KEY,
    report_id uuid NOT NULL REFERENCES report(id),
    position integer NOT NULL,
    UNIQUE (report_id, position)
);

CREATE TABLE confirmation (
    incident_id uuid NOT NULL REFERENCES incident(id),
    citizen_id uuid NOT NULL,
    confirmed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (incident_id, citizen_id)
);

CREATE TABLE incident_transition (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incident(id),
    actor_id uuid NOT NULL,
    previous_state varchar(16),
    next_state varchar(16) NOT NULL,
    reason varchar(500) NOT NULL,
    occurred_at timestamptz NOT NULL
);
CREATE INDEX incident_transition_history_idx ON incident_transition(incident_id, id);

CREATE FUNCTION urbanfix_distance_m(latitude_a double precision, longitude_a double precision,
                                   latitude_b double precision, longitude_b double precision)
RETURNS double precision LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT 12742000 * asin(sqrt(least(1.0, power(sin(radians(latitude_b - latitude_a) / 2), 2) +
           cos(radians(latitude_a)) * cos(radians(latitude_b)) *
           power(sin(radians(longitude_b - longitude_a) / 2), 2))));
$$;

CREATE VIEW incident_summary AS
SELECT i.*, count(r.id)::integer AS report_count,
       coalesce(max(CASE r.severity WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END), 0) AS severity_level,
       (SELECT count(*)::integer FROM confirmation c WHERE c.incident_id = i.id) AS confirmation_count,
       (20 * coalesce(max(CASE r.severity WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END), 0)
         + 2 * count(r.id) + floor(greatest(0, extract(epoch FROM now() - i.created_at)) / 86400))::double precision AS priority
FROM incident i
LEFT JOIN report r ON r.incident_id = i.id AND r.status <> 'REJECTED'
GROUP BY i.id;
