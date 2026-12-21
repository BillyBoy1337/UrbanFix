# How to run UrbanFix (the easy version)

The main README has all the details. This is the short version I'd give a friend who just wants to see the app working.

UrbanFix is a small web app where people report broken EV chargers, and the city team checks the report, sends a technician and closes it once it's fixed. Everything runs in Docker on your own computer. The chargers, people and incidents are all made up.

## What you need

- **Docker Desktop**, open and running. Give it around 4 GB of memory.
- **Python 3** and a terminal (on Mac or Linux the normal Terminal is fine; on Windows use Git Bash or WSL).
- **Java 21** only if you want to run the tests. You don't need it just to run the app.

## Run it in 4 steps

**1. Get the code.**

```sh
git clone https://github.com/BillyBoy1337/UrbanFix.git
cd UrbanFix
```

Or download the ZIP from GitHub, unzip it and open a terminal in that folder.

**2. Make your `.env` file.**

```sh
cp .env.example .env
```

Open `.env` and fill in every empty value with any random text. A quick way to get random values is to run `openssl rand -hex 24` once for each line.

`URBANFIX_DEMO_PASSWORD` is the password you'll use to log in, so pick something you'll remember. It needs at least 12 characters.

**3. Start everything.**

```sh
./scripts/start-local.sh
```

The first time takes a few minutes because it builds everything. Wait until you see **`UrbanFix is ready`**.

If your laptop doesn't have much memory, use this instead:

```sh
./scripts/start-local.sh --lite --build
```

**4. Open the app.**

Go to **http://127.0.0.1:8080** in your browser.

## Logging in

All accounts use the password you put in `URBANFIX_DEMO_PASSWORD`.

| Who | Email | What they do |
| --- | --- | --- |
| Citizen | `citizen@urbanfix.test` | Finds chargers and reports faults |
| Moderator | `moderator@urbanfix.test` | Checks if reports are real |
| Asset operator | `operator@urbanfix.test` | Looks after the chargers and sends a team |
| Technical team | `team@urbanfix.test` | Repairs the charger |
| Administrator | `admin@urbanfix.test` | Manages accounts, settings and service health |

A good way to see the whole flow: log in as the **citizen** and report a fault, then the **moderator** validates it, then the **operator** assigns a team, then the **team** marks it repaired.

## Stopping it

```sh
./scripts/stop-local.sh
```

Your data stays saved for next time. Next time you can start faster with `./scripts/start-local.sh --no-build`.

## Other useful links (while it's running)

- Grafana dashboards: http://127.0.0.1:3000 (user `admin`, password is `GRAFANA_ADMIN_PASSWORD` from `.env`)
- Prometheus: http://127.0.0.1:9090/targets
- Zipkin traces: http://127.0.0.1:9411/zipkin/
- API docs (Swagger): http://127.0.0.1:8080/docs/assets/swagger-ui.html

## If something goes wrong

- **Port already in use:** something else is using 8080, 3000, 9090, 9411 or 18084-18086. Close it and start again.
- **The first pages show errors:** wait 20-30 seconds. The services need a moment to find each other.
- **Can't log in after changing `.env`:** the database remembers the old passwords. Either put the old values back, or reset everything with `docker compose -p urbanfix-delivery --profile observability down -v` (this deletes the data).

## Reading the documentation

Open **`Documentation/index.html`** in your browser. It links to all the other pages. If you only have a few minutes, I'd read them in this order:

1. `user-guide.html` - what each page of the app does, with screenshots
2. `architecture.html` - how the services fit together
3. `technical-report.html` - the full report
4. `diagrams.html` - all the diagrams in one place

The rest (API reference, database design, security, deployment, testing) are there if you want to go deeper.

## Demo screenshots

Most of these were taken with sample data. The ones marked *(live)* come from the full system running in Docker.

### Getting started

![Home page](Documentation/screenshots/preview-home.png)
**Home page.** The first thing you see. It explains what UrbanFix does and lets you go to the charger search or sign in.

![Sign-in page](Documentation/screenshots/preview-login.png)
**Sign in.** Everyone uses the same login page. What you see after logging in depends on your role.

### Citizen

![Charger search](Documentation/screenshots/preview-chargers-light.png)
**Charger search.** Search chargers by name, zone or distance, and see them as a list and on a map.

![Charger details](Documentation/screenshots/preview-charger-detail.png)
**Charger details.** Info about one charger and its open problems. This is where you start a report.

![Citizen overview](Documentation/screenshots/preview-dashboard-citizen.png)
**Citizen overview.** Your reports and what's happening with each of them.

![Report form](Documentation/screenshots/preview-report-form.png)
**Report form.** Pick the fault type and how serious it is, mark the position and add 1 to 3 photos. If someone already reported the same fault nearby, both reports get joined into one incident.

![Incident page](Documentation/screenshots/preview-incident-citizen.png)
**Incident page.** The full history of one incident, from New to Closed. Once it's fixed the citizen can confirm the repair or complain.

![Notifications](Documentation/screenshots/preview-notifications.png)
**Notifications.** You get a notification every time one of your incidents changes.

### Moderator

![Moderator overview](Documentation/screenshots/preview-dashboard-moderator.png)
**Moderator overview.** New reports waiting to be checked.

![Moderator review](Documentation/screenshots/preview-moderator-review.png)
**Reviewing a report.** The moderator looks at the photos and details, then validates or rejects it.

![Complaints](Documentation/screenshots/preview-moderator-complaints.png)
**Complaints.** Where citizens' complaints about a repair end up.

### Asset operator

![Operator overview](Documentation/screenshots/preview-dashboard-operator.png)
**Operator overview.** Incidents sorted by priority, so the most urgent ones are at the top.

![Charger inventory](Documentation/screenshots/preview-operator-chargers.png)
**Charger inventory.** The operator adds and edits their chargers here.

![Assign a team](Documentation/screenshots/preview-operator-assign.png)
**Assigning a team.** The operator picks which technical team should fix the incident.

### Technical team

![Team overview](Documentation/screenshots/preview-dashboard-team.png)
**Team overview.** The jobs assigned to this team.

![Recording a repair](Documentation/screenshots/preview-team-repair.png)
**Recording a repair.** The team starts the work, writes what they did and marks it resolved.

### Administrator

![Admin overview](Documentation/screenshots/preview-dashboard-admin.png)
**Admin overview.** Health of every service and its replicas, with a link to Grafana.

![Admin overview, all services up](Documentation/screenshots/real-admin-full.png)
**Admin overview, everything running** *(live)*. All services are up.

![Admin overview, one replica down](Documentation/screenshots/real-admin-degraded.png)
**Admin overview, one replica stopped** *(live)*. I stopped one of the two Assets replicas on purpose. The page shows it as degraded and the app keeps working with the other one.

![Accounts](Documentation/screenshots/preview-admin-accounts.png)
**Accounts.** Change roles, connect teams to operators, and suspend or reactivate users.

![Catalogue](Documentation/screenshots/preview-admin-catalogue.png)
**Catalogue.** Add charger categories and fault types.

![Analytics](Documentation/screenshots/preview-analytics-light.png)
**Analytics.** Filter incidents and see trends, charts and a heat map of where faults happen.

![Priority simulator](Documentation/screenshots/preview-priority-simulator.png)
**Priority simulator.** Change the weights of the priority score (severity, number of reports, age, zone) and preview the new ranking before saving it.

### Everyone

![Profile](Documentation/screenshots/preview-profile.png)
**Profile and settings.** Change your details, password and theme.

### Dark theme

![Citizen overview dark](Documentation/screenshots/preview-dashboard-citizen-dark.png)
**Citizen overview in dark theme.**

![Charger map dark](Documentation/screenshots/preview-chargers-dark.png)
**Charger map in dark theme.**

![Map popup dark](Documentation/screenshots/real-popup-dark.png)
**Map popup in dark theme** *(live)*. Clicking a charger on the map opens a small popup.

![Analytics dark](Documentation/screenshots/preview-analytics-dark.png)
**Analytics in dark theme.**

### On a phone

![Mobile overview](Documentation/screenshots/preview-mobile-citizen.png)
**Citizen overview on a phone.** The layout changes for narrow screens.

![Mobile report](Documentation/screenshots/preview-mobile-report.png)
**Report form on a phone.** So people can report a fault right there at the charger.
