CREATE FUNCTION urbanfix_priority_points(severity_level integer, report_count integer, created_at timestamptz,
                                        severity_weight integer, report_weight integer, age_weight integer,
                                        zone_weight integer)
RETURNS TABLE(severity integer, reports bigint, age numeric, zone integer)
LANGUAGE sql STABLE PARALLEL SAFE AS $$
    SELECT severity_weight * severity_level,
           report_weight::bigint * report_count,
           age_weight * floor(greatest(0, extract(epoch FROM now() - created_at)) / 86400),
           zone_weight;
$$;

CREATE OR REPLACE VIEW incident_summary AS
WITH incidents_with_counts AS (
    SELECT i.*, count(r.id)::integer AS report_count,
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
