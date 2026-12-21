# UrbanFix

UrbanFix is a web application for reporting faults in public EV chargers and following them until they are repaired. It is a project for *Distributed Applications* (2026/2027), built as independent Spring Boot services. All chargers, people and incidents are fictional, and the system has no connection to real chargers.

## Main features

- Charger search by text, zone and distance, with a list and a map.
- Fault reports with severity, position and 1 to 3 photos.
- Reports about the same fault become one incident: same fault type, same charger or within 25 m, within 24 hours.
- A workflow with history: New, Validated, Assigned, In progress, Resolved, Closed, or Rejected.
- Five roles, notifications, confirmations, complaints and account management.
- **Module D, prioritization and analytics:** a priority score from severity, number of reports, age and zone; a simulator for the weights; statistics, a heat map and Grafana dashboards.

## Architecture

```text
Browser --> Gateway --+--> Frontend (pages) --> Identity, Assets, Incidents
            :8080     +--> Identity, Assets (2 replicas), Incidents (REST API)

Incidents --> Identity, Assets, Photos        (OpenFeign with circuit breakers)
Identity, Assets, Incidents, Photos --> PostgreSQL, one database each
All services --> Discovery (Eureka), Prometheus + Grafana, Zipkin
```

| Folder | Responsibility |
| --- | --- |
| `gateway` | Entry point and routes |
| `discovery` | Eureka registry |
| `frontend` | Thymeleaf pages and browser session |
| `identity` | Accounts, roles, tokens |
| `assets` | Chargers, categories, fault types |
| `incidents` | Reports, grouping, workflow, notifications, priority, analytics |
| `photos` | Image checks, thumbnails and storage |
| `shared` | Common records, security and error handling |
| `platform-checks` | Compatibility test of the platform versions |
| `deploy` | Database creation, Prometheus and Grafana configuration |
| `scripts` | Start, stop, readiness check, optional demo history |
| `postman` | API test collection and its environment |

**Technology:** Java 21, Spring Boot 4.1.2, Spring Cloud 2025.1.4 (Gateway, Eureka, OpenFeign, Resilience4j), Spring Security, Thymeleaf, Bootstrap, Leaflet, PostgreSQL 17, Flyway, Docker Compose, Prometheus, Grafana, Zipkin.

## Prerequisites

- Docker Desktop with Compose v2. The complete system used about 3.1 GB of container memory.
- Python 3 and a bash shell for the start script.
- Free ports 8080, 18084 to 18086, 3000, 9090 and 9411.
- Java 21 only to run the tests. Docker builds the application itself.

## Configuration

Create `.env` and give every empty value its own secret, for example from `openssl rand -hex 24`:

```sh
cp .env.example .env
```

`URBANFIX_DEMO_PASSWORD` is the password of all demonstration accounts and needs at least 12 characters. Keep the file after the first start, because PostgreSQL stores the database passwords in its volume.

## Start

```sh
./scripts/start-local.sh
```

The script builds the images one by one, starts 12 containers in order, and prints `UrbanFix is ready` after real requests have passed through the Gateway. The first build takes several minutes. Later, add `--no-build` to start faster.

With less memory, use `./scripts/start-local.sh --lite --build`. It runs 8 containers, with one Assets replica and no monitoring.

Docker Compose also works directly, without bash or Python. It builds the images in parallel, so it needs more memory, and the first pages can fail for some seconds until the services find each other:

```sh
docker compose -p urbanfix-delivery --profile observability up --build -d
```

## Demonstration accounts

The first start creates these accounts and six chargers. The password is your `URBANFIX_DEMO_PASSWORD`.

| Role | Login |
| --- | --- |
| Citizen | `citizen@urbanfix.test` |
| Asset operator | `operator@urbanfix.test` |
| Technical team | `team@urbanfix.test` |
| Moderator | `moderator@urbanfix.test` |
| Administrator | `admin@urbanfix.test` |

Optional larger dataset (36 chargers, 96 incidents): set `URBANFIX_DEMO_EXPANDED=true` in `.env`, start the application, then run `python3 scripts/seed-demo-history.py --fictional-demo`.

## Addresses

| What | Address |
| --- | --- |
| Application | <http://127.0.0.1:8080> |
| Swagger UI: Assets | <http://127.0.0.1:8080/docs/assets/swagger-ui.html> |
| Swagger UI: Identity, Incidents, Photos | <http://127.0.0.1:18084/swagger-ui.html>, [18085](http://127.0.0.1:18085/swagger-ui.html), [18086](http://127.0.0.1:18086/swagger-ui.html) |
| Grafana (user `admin`, password `GRAFANA_ADMIN_PASSWORD`) | <http://127.0.0.1:3000> |
| Prometheus targets | <http://127.0.0.1:9090/targets> |
| Zipkin traces | <http://127.0.0.1:9411/zipkin/> |

## Tests

```sh
./mvnw verify
```

This runs 51 unit and integration tests. It needs Java 21 and a running Docker, because the integration tests start PostgreSQL.

For the API tests, import both files from `postman/` into Postman, set `demoPassword` in the environment, and run the collection against the running application. It creates demonstration data.

## Stop

```sh
./scripts/stop-local.sh
```

Databases and photos are kept. To delete them as well: `docker compose -p urbanfix-delivery --profile observability down -v`.

## Known limitations

UrbanFix was run on one computer only, without a cloud deployment or load test. A few requests can fail while a replica stops, the Gateway does not retry, and Frontend keeps sessions in memory.

The technical report, architecture, database design and other documents are delivered separately in the `Documentation` folder.
