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
CROSS JOIN LATERAL (
    SELECT s.severity * i.severity_level AS severity,
           s.reports::bigint * i.report_count AS reports,
           s.age_per_day * floor(greatest(0, extract(epoch FROM now() - i.created_at)) / 86400) AS age,
           coalesce(z.weight, 0) AS zone
) points;
