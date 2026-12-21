CREATE TABLE account (
    id uuid PRIMARY KEY,
    row_version bigint NOT NULL DEFAULT 0,
    email varchar(254) NOT NULL UNIQUE,
    display_name varchar(100) NOT NULL,
    phone varchar(32) NOT NULL DEFAULT '',
    password_hash varchar(100) NOT NULL,
    role varchar(32) NOT NULL CHECK (role IN ('CITIZEN','ASSET_OPERATOR','TECHNICAL_TEAM','MODERATOR','ADMIN')),
    operator_id uuid REFERENCES account(id),
    suspended boolean NOT NULL DEFAULT false,
    token_version bigint NOT NULL DEFAULT 0,
    theme varchar(16) NOT NULL DEFAULT 'SYSTEM' CHECK (theme IN ('SYSTEM','LIGHT','DARK')),
    show_map boolean NOT NULL DEFAULT true,
    search_radius integer NOT NULL DEFAULT 2500 CHECK (search_radius BETWEEN 100 AND 10000),
    default_zone varchar(40) NOT NULL DEFAULT '',
    CHECK ((role = 'TECHNICAL_TEAM') = (operator_id IS NOT NULL))
);

CREATE INDEX account_operator_team_idx ON account(operator_id) WHERE role = 'TECHNICAL_TEAM' AND suspended = false;

CREATE TABLE token_key (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    secret bytea NOT NULL CHECK (octet_length(secret) >= 32)
);
