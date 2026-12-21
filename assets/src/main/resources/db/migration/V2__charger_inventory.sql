CREATE TABLE problem_type (
    category varchar(32) NOT NULL REFERENCES asset_category(code),
    code varchar(32) NOT NULL,
    label varchar(100) NOT NULL,
    PRIMARY KEY (category, code)
);

INSERT INTO problem_type(category, code, label) VALUES
    ('EV_CHARGER', 'NOT_CHARGING', 'Not charging'),
    ('EV_CHARGER', 'DAMAGED_SOCKET', 'Damaged socket'),
    ('EV_CHARGER', 'STATION_OCCUPIED', 'Station occupied'),
    ('EV_CHARGER', 'WRONG_PRICE', 'Wrong price');

CREATE TABLE charger (
    id uuid PRIMARY KEY,
    row_version bigint NOT NULL DEFAULT 0,
    operator_id uuid NOT NULL,
    name varchar(100) NOT NULL,
    address varchar(240) NOT NULL,
    zone varchar(40) NOT NULL,
    latitude double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    category varchar(32) NOT NULL REFERENCES asset_category(code),
    connector varchar(40) NOT NULL,
    power_kw numeric(7, 2) NOT NULL CHECK (power_kw BETWEEN 1 AND 1000),
    price_per_kwh numeric(5, 2) NOT NULL CHECK (price_per_kwh BETWEEN 0 AND 20),
    active boolean NOT NULL DEFAULT true
);

CREATE INDEX charger_active_zone_idx ON charger(zone) WHERE active;
CREATE INDEX charger_operator_idx ON charger(operator_id);

CREATE FUNCTION urbanfix_distance_m(latitude_a double precision, longitude_a double precision,
                                   latitude_b double precision, longitude_b double precision)
RETURNS double precision LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT 12742000 * asin(sqrt(least(1.0, power(sin(radians(latitude_b - latitude_a) / 2), 2) +
           cos(radians(latitude_a)) * cos(radians(latitude_b)) *
           power(sin(radians(longitude_b - longitude_a) / 2), 2))));
$$;
