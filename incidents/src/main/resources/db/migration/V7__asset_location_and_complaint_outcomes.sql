-- incident.latitude/longitude stay exactly as first reported. These columns record where the affected
-- charger is. Existing rows start empty and AssetLocationBackfill fills them from the Assets service.
ALTER TABLE incident
    ADD COLUMN asset_latitude double precision CHECK (asset_latitude BETWEEN -90 AND 90),
    ADD COLUMN asset_longitude double precision CHECK (asset_longitude BETWEEN -180 AND 180),
    ADD CONSTRAINT incident_asset_location_complete CHECK ((asset_latitude IS NULL) = (asset_longitude IS NULL));

DROP VIEW business_incident_summary;
DROP VIEW incident_summary;

CREATE VIEW incident_summary AS
WITH incidents_with_counts AS (
    SELECT i.*, coalesce(i.asset_latitude, i.latitude) AS map_latitude,
           coalesce(i.asset_longitude, i.longitude) AS map_longitude,
           count(r.id)::integer AS report_count,
           coalesce(max(CASE r.severity WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END), 0) AS severity_level,
           (SELECT count(*)::integer FROM confirmation c WHERE c.incident_id = i.id) AS confirmation_count
    FROM incident i
    LEFT JOIN report r ON r.incident_id = i.id AND r.status <> 'REJECTED'
    GROUP BY i.id
)
SELECT i.*, (points.severity + points.reports + points.age + points.zone)::double precision AS priority,
       points.severity AS severity_points, points.reports AS report_points,
       points.age AS age_points, points.zone AS zone_points
FROM incidents_with_counts i
CROSS JOIN priority_setting s
LEFT JOIN priority_zone z ON z.zone=lower(i.zone)
CROSS JOIN LATERAL urbanfix_priority_points(i.severity_level, i.report_count, i.created_at,
                                             s.severity, s.reports, s.age_per_day, coalesce(z.weight,0)) points;

CREATE VIEW business_incident_summary AS
SELECT id, asset_name, fault_label, category, zone, state, created_at, resolved_at, report_count,
       confirmation_count, severity_level, priority
FROM incident_summary
WHERE NOT hidden;

-- A notification now refers to either a status change or a reviewed complaint.
ALTER TABLE notification
    ALTER COLUMN transition_id DROP NOT NULL,
    ADD COLUMN complaint_id uuid UNIQUE REFERENCES complaint(id),
    ADD CONSTRAINT notification_single_source CHECK (num_nonnulls(transition_id, complaint_id) = 1);
