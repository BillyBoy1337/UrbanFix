#!/usr/bin/env python3
"""Import namespaced, fictional history into an explicitly enabled local Compose demo."""

import argparse
import csv
import hashlib
import io
import os
import struct
import subprocess
import uuid
import zlib
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NAMESPACE = uuid.UUID("18f312f2-0cb9-46b0-9d87-e5764fb40484")
STATES = ["NEW", "VALIDATED", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "CLOSED"]
FAULT_COMMENTS = {
    "NOT_CHARGING": "The connector locks but the charging session stops after a few seconds.",
    "DAMAGED_SOCKET": "The connector housing is damaged and the latch sticks when released.",
    "STATION_OCCUPIED": "The terminal shows the bay as occupied while the space is empty.",
    "WRONG_PRICE": "The rate on the terminal differs from the price listed at the station.",
}
REASONS = [
    "First report received",
    "Evidence verified against the station and the reported symptoms.",
    "Assigned to the team responsible for this station.",
    "The technician inspected the charger and started the repair.",
    "Repairs completed and the charging session was checked.",
    "Operator verified the repair record and closed the incident.",
]
TEAM_FOR = {21: (31, 33), 22: (32, 34), 23: (35, 36)}


def key(kind, number):
    return str(uuid.uuid5(NAMESPACE, f"{kind}:{number}"))


def account(number):
    return f"10000000-0000-4000-8000-{number:012d}"


def png_fixture(repaired=False):
    """Draw an original small EV charger illustration using only the standard library."""
    width, height = 240, 150
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for x in range(width):
            color = (222, 235, 231)
            if y >= 122:
                color = (180, 197, 192)
            if 78 <= x <= 150 and 18 <= y <= 123:
                color = (11, 75, 58)
            if 88 <= x <= 140 and 29 <= y <= 56:
                color = (246, 250, 249)
            if (x - 113) ** 2 + (y - 82) ** 2 < 16 ** 2:
                color = (115, 228, 180) if repaired else (245, 160, 77)
            if 147 <= x <= 178 and 89 <= y <= 96 or 171 <= x <= 178 and 68 <= y <= 96:
                color = (26, 40, 46)
            rows.extend(color)

    def chunk(label, data):
        return struct.pack(">I", len(data)) + label + data + struct.pack(">I", zlib.crc32(label + data))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def sql_value(value):
    if value is None:
        return "NULL"
    if isinstance(value, int):
        return str(value)
    if isinstance(value, datetime):
        value = value.isoformat()
    return "'" + str(value).replace("'", "''") + "'"


def insert(table, columns, rows, on_conflict=""):
    if not rows:
        return ""
    values = ",\n".join("(" + ", ".join(map(sql_value, row)) + ")" for row in rows)
    return f"INSERT INTO {table} ({columns}) VALUES\n{values}\n{on_conflict};\n"


def fingerprint(fields, photo):
    digests = [hashlib.sha256(str(field).encode()).digest() for field in fields]
    digests.append(hashlib.sha256(photo).digest())
    return hashlib.sha256(b"".join(digests)).hexdigest()


def demo_rows(stations, catalog, today):
    rows = {table: [] for table in ("incident", "report", "report_photo", "confirmation", "complaint",
                                    "abuse_flag", "report_decision", "transition", "recipient", "media")}
    evidence = ROOT / "scripts/demo-evidence"
    photos = {path.stem: (path.read_bytes(), (evidence / (path.stem + "-thumb.png")).read_bytes())
              for path in evidence.glob("*.jpg")}
    legacy_fault, legacy_repair = png_fixture(), png_fixture(True)
    for number in range(96):
        station = stations[number % len(stations)]
        asset, owner, asset_name, zone, lat, lon = station
        owner_number = int(owner.rsplit("-", 1)[1])
        fault = list(FAULT_COMMENTS)[(number + number // 9) % len(FAULT_COMMENTS)]
        fault_image = photos[{"DAMAGED_SOCKET": "socket", "NOT_CHARGING": "cable"}.get(fault, "repaired-station")]
        repair_image = photos["repaired-socket" if fault == "DAMAGED_SOCKET" else "repaired-station"]
        incident = key("incident", number)
        age = 2 + number % 14 if number < 18 else 10 + (number - 18) * 75 // 77
        created = today - timedelta(days=age) + timedelta(minutes=(number * 97) % 880)
        if number < 18:
            stage = STATES[number % 4]
        else:
            stage = "REJECTED" if number % 9 == 0 else "RESOLVED" if number % 4 == 0 else "CLOSED"
        repaired = stage in ("RESOLVED", "CLOSED")
        resolved_at = created + timedelta(hours=10 + number % 28) if repaired else None
        repair_batch = key("repair-batch", number) if repaired else None
        repair_photo = key("repair-photo", number) if repaired else None
        team = account(TEAM_FOR[owner_number][number // 3 % 2])
        moderator = account(41 if number % 3 else 42)
        rows["incident"].append((incident, asset, owner, team if stage in STATES[2:] else None,
                                  asset_name, "EV_CHARGER", fault, catalog[fault], zone, lat, lon, stage,
                                  created, resolved_at, repair_batch, repair_photo))
        if repaired:
            rows["media"].append((repair_batch, repair_photo, *repair_image, legacy_repair))
        reporters = []
        for index in range(2 if number % 3 == 0 else 1):
            reporter = account(11 if number % 8 == 0 and index == 0 else 100 + (number * 7 + index) % 20)
            reporters.append(reporter)
            record = number * 2 + index
            report, batch, photo = (key(kind, record) for kind in ("report", "report-batch", "report-photo"))
            severity = ["LOW", "MEDIUM", "HIGH"][(number + index) % 3]
            decision = "PENDING" if stage == "NEW" else "REJECTED" if stage == "REJECTED" else "ACCEPTED"
            comment = (FAULT_COMMENTS[fault] if index == 0 else
                       "I tried again later and observed the same behaviour at this station.")
            normalized = (format(Decimal(value).normalize(), "f") for value in (lat, lon))
            digest = fingerprint((asset, fault, comment, severity, *normalized), fault_image[0])
            rows["report"].append((report, incident, reporter, asset, key("submission", record), digest, batch,
                                   comment, severity, decision, lat, lon, created + timedelta(minutes=15 * index)))
            rows["media"].append((batch, photo, *fault_image, legacy_fault))
            rows["report_photo"].append((photo, report, 0))
            if decision != "PENDING":
                rows["report_decision"].append((report, moderator, decision,
                                               "Evidence reviewed in this fictional demo case.",
                                               created + timedelta(hours=1, minutes=15 * index)))
        confirmer = account(12)
        confirmed = number % 4 == 1
        if confirmed:
            rows["confirmation"].append((incident, confirmer, created + timedelta(minutes=45)))
        chronological = ["NEW", "REJECTED"] if stage == "REJECTED" else STATES[:STATES.index(stage) + 1]
        previous = None
        for state in chronological:
            step = STATES.index(state) if state != "REJECTED" else 1
            moment = created + timedelta(hours=step * 2)
            if state in ("RESOLVED", "CLOSED"):
                moment = resolved_at + timedelta(hours=4 if state == "CLOSED" else 0)
            actor = {
                "NEW": reporters[0], "VALIDATED": moderator, "ASSIGNED": owner,
                "IN_PROGRESS": team, "RESOLVED": team, "CLOSED": owner, "REJECTED": moderator,
            }[state]
            reason = "All reports were rejected by moderation" if state == "REJECTED" else REASONS[step]
            rows["transition"].append((incident, actor, previous, state, reason, moment))
            recipients = reporters[:1] if state == "NEW" else reporters + ([confirmer] if confirmed else [])
            rows["recipient"].extend((incident, state, reader, moment + timedelta(hours=2) if age > 14 else None)
                                     for reader in recipients)
            previous = state
        if number % 8 == 0:
            status = ("OPEN", "UPHELD", "DISMISSED")[(number // 8) % 3]
            reason = None if status == "OPEN" else "The moderator reviewed the incident and attached evidence."
            rows["complaint"].append((key("complaint", number), incident, key("report", number * 2),
                                      confirmer, "Please review the reported symptoms and station information.", status,
                                      reason, moderator if reason else None, created + timedelta(hours=1),
                                      created + timedelta(hours=26) if reason else None, key("complaint-key", number)))
        if stage == "REJECTED" and len(rows["abuse_flag"]) < 3:
            reviewed = len(rows["abuse_flag"]) > 0
            rows["abuse_flag"].append((key("flag", number), key("report", number * 2), incident, reporters[0], moderator,
                                       "The evidence did not depict this charging station.", "REVIEWED" if reviewed else "OPEN",
                                       account(1) if reviewed else None, created + timedelta(hours=4),
                                       created + timedelta(hours=24) if reviewed else None))
    return rows


def photos_sql(media):
    # Compute the same SHA-256 fingerprint as PhotoStore for a one-image batch.
    batches = [(batch, "\\x" + hashlib.sha256(hashlib.sha256(image).digest()).hexdigest())
               for batch, _, image, _, _ in media]
    stored = [(photo, batch, 0, "image/jpeg", "\\x" + image.hex(), "\\x" + thumb.hex())
              for batch, photo, image, thumb, _ in media]
    # Upgrade the rendered media of reserved legacy records only when both original PNGs match.
    # Original submission and upload fingerprints still describe the originally submitted bytes.
    upgrades = [(photo, batch, "\\x" + legacy.hex()) for batch, photo, _, _, legacy in media]
    return ("BEGIN; SET LOCAL standard_conforming_strings=on;\n"
            + insert("photo_batch", "id,fingerprint", batches, "ON CONFLICT (id) DO NOTHING")
            + "CREATE TEMP TABLE demo_media (LIKE stored_photo) ON COMMIT DROP;\n"
            + insert("demo_media", "id,batch_id,position,mime_type,content,thumbnail", stored)
            + "INSERT INTO stored_photo SELECT * FROM demo_media ON CONFLICT (id) DO NOTHING;\n"
            + "CREATE TEMP TABLE demo_legacy (id uuid, batch_id uuid, image bytea) ON COMMIT DROP;\n"
            + insert("demo_legacy", "id,batch_id,image", upgrades)
            + """UPDATE stored_photo p SET mime_type=m.mime_type, content=m.content, thumbnail=m.thumbnail
                 FROM demo_media m JOIN demo_legacy l USING (id,batch_id)
                 WHERE p.id=l.id AND p.batch_id=l.batch_id AND p.mime_type='image/png'
                   AND p.content=l.image AND p.thumbnail=l.image;
                 COMMIT;
              """)


def incidents_sql(rows):
    known = ", ".join(sql_value(row[0]) for row in rows["incident"])
    columns = {
        "incident": "id,asset_id,operator_id,team_id,asset_name,category,fault_code,fault_label,zone,latitude,longitude,state,created_at,resolved_at,resolution_batch,resolution_photo",
        "report": "id,incident_id,reporter_id,asset_id,submission_key,fingerprint,batch_id,comment,severity,status,latitude,longitude,created_at",
        "report_photo": "photo_id,report_id,position",
        "report_decision": "report_id,moderator_id,status,reason,decided_at",
        "confirmation": "incident_id,citizen_id,confirmed_at",
        "complaint": "id,incident_id,report_id,citizen_id,reason,status,decision_reason,moderator_id,created_at,decided_at,idempotency_key",
        "abuse_flag": "id,report_id,incident_id,citizen_id,moderator_id,reason,status,reviewed_by,created_at,reviewed_at",
        "incident_transition": "incident_id,actor_id,previous_state,next_state,reason,occurred_at",
        "demo_recipient": "incident_id,state,recipient_id,read_at",
    }
    output = [rf"""BEGIN;
SET LOCAL standard_conforming_strings=on;
SELECT pg_advisory_xact_lock(640162831);
SELECT count(*)=0 AS import_history FROM incident WHERE id IN ({known}) \gset
\if :import_history
"""]
    output.extend(insert(table, names, rows[table]) for table, names in list(columns.items())[:7])
    output.append(insert("incident_transition", columns["incident_transition"], rows["transition"]))
    output.append("CREATE TEMP TABLE demo_recipient(incident_id uuid,state text,recipient_id uuid,read_at timestamptz) ON COMMIT DROP;\n")
    output.append(insert("demo_recipient", columns["demo_recipient"], rows["recipient"]))
    output.append(r"""INSERT INTO notification(transition_id,recipient_id,read_at)
SELECT t.id,r.recipient_id,r.read_at FROM demo_recipient r
JOIN incident_transition t ON t.incident_id=r.incident_id AND t.next_state=r.state;
\endif
COMMIT;
""")
    return "".join(output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fictional-demo", action="store_true", required=True,
                        help="Confirm this local Compose project is intended for fictional demonstration data.")
    parser.parse_args()
    compose = ["docker", "compose", "-p", os.environ.get("URBANFIX_COMPOSE_PROJECT", "urbanfix-delivery"),
               "--env-file", os.environ.get("URBANFIX_ENV_FILE", ".env")]
    settings = subprocess.run([*compose, "exec", "-T", "identity", "printenv",
                               "URBANFIX_DEMO_ENABLED", "URBANFIX_DEMO_EXPANDED"],
                              cwd=ROOT, text=True, capture_output=True, check=True).stdout.splitlines()
    if settings != ["true", "true"]:
        raise SystemExit("Start this demo with both URBANFIX_DEMO_ENABLED and URBANFIX_DEMO_EXPANDED set to true.")

    def database(service, query):
        # The standard PostgreSQL container accepts local Unix socket access for its service DB roles.
        return subprocess.run([*compose, "exec", "-T", "postgres", "psql", "-Xq", "-v", "ON_ERROR_STOP=1",
                               "--csv", "-t", "-U", service, "-d", service],
                              cwd=ROOT, input=query, text=True, stdout=subprocess.PIPE, check=True).stdout

    stations = list(csv.reader(io.StringIO(database("assets", """
        SELECT id,operator_id,name,zone,latitude,longitude FROM charger
        WHERE id BETWEEN '20000000-0000-4000-8000-000000000101' AND '20000000-0000-4000-8000-000000000130'
          AND active AND category='EV_CHARGER' ORDER BY id;
    """))))
    catalog = dict(csv.reader(io.StringIO(database("assets", """
        SELECT code,label FROM problem_type WHERE category='EV_CHARGER';
    """))))
    if len(stations) != 30 or not set(FAULT_COMMENTS).issubset(catalog):
        raise SystemExit("The expanded charger dataset or its fault catalogue is incomplete.")
    expected = {account(number): ("TECHNICAL_TEAM", account(owner))
                for owner, teams in TEAM_FOR.items() for number in teams}
    expected.update({account(number): ("ASSET_OPERATOR", "") for number in TEAM_FOR})
    expected.update({account(number): ("CITIZEN", "") for number in (11, 12, *range(100, 120))})
    expected.update({account(number): ("MODERATOR", "") for number in (41, 42)})
    expected[account(1)] = ("ADMIN", "")
    candidates = ", ".join(map(sql_value, expected))
    actual = {identifier: (role, owner) for identifier, role, owner in csv.reader(io.StringIO(database("identity",
              f"SELECT id,role,operator_id FROM account WHERE NOT suspended AND id IN ({candidates});")))}
    if expected != actual or any(station[1] not in {account(number) for number in TEAM_FOR} for station in stations):
        raise SystemExit("The fictional account roles or station ownership no longer match this history dataset.")

    today = datetime.now(timezone.utc).replace(hour=0, minute=0, second=0, microsecond=0)
    rows = demo_rows(stations, catalog, today)
    database("photos", photos_sql(rows["media"]))
    database("incidents", incidents_sql(rows))
    selected = ", ".join(sql_value(row[0]) for row in rows["incident"])
    counts = database("incidents", f"""
        SELECT
            (SELECT count(*) FROM incident WHERE id IN ({selected})),
            (SELECT count(*) FROM report WHERE incident_id IN ({selected})),
            (SELECT count(*) FROM complaint WHERE incident_id IN ({selected}));
    """).strip()
    print(f"Fictional history present (incidents,reports,complaints): {counts}")


if __name__ == "__main__":
    main()
