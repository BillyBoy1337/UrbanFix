CREATE TABLE asset_category (
    code varchar(32) PRIMARY KEY,
    label varchar(100) NOT NULL
);

INSERT INTO asset_category(code, label) VALUES ('EV_CHARGER', 'EV chargers');
