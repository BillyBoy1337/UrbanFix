CREATE TABLE abuse_flag (
    id uuid PRIMARY KEY,
    report_id uuid NOT NULL UNIQUE REFERENCES report(id),
    incident_id uuid NOT NULL REFERENCES incident(id),
    citizen_id uuid NOT NULL,
    moderator_id uuid NOT NULL,
    reason varchar(500) NOT NULL,
    status varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','REVIEWED')),
    reviewed_by uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    reviewed_at timestamptz
);

CREATE INDEX abuse_flag_queue_idx ON abuse_flag(status, created_at DESC);
