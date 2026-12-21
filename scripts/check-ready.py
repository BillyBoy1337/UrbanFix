#!/usr/bin/env python3
"""Verify through the Gateway that UrbanFix serves requests end to end.

Container health shows that each JVM is up. It does not show that the services can already find each other through
Eureka. This check repeats a fixed set of read-only requests until every one passes twice in a row, or until the
deadline. Only connection failures and 502, 503 and 504 responses are repeated. Any other unexpected answer is a
real fault and stops the check immediately.

The core checks need no account: a rejected sign-in or token proves that the request reached Identity. When demo
seeding is enabled, the check also opens the overview of all five demo roles.
"""
import http.cookiejar
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

TRANSIENT = {502, 503, 504}
CSRF = re.compile(r'<input[^>]+name="_csrf"[^>]+value="([^"]+)"')
ROLES = ("citizen", "operator", "team", "moderator", "admin")


class NotReady(Exception):
    """The request could not be served yet."""


class Fault(Exception):
    """The answer will not change by waiting."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, new_url):
        return None


def settings():
    values = {}
    env_file = os.environ.get("URBANFIX_ENV_FILE")
    if env_file and Path(env_file).is_file():
        for line in Path(env_file).read_text().splitlines():
            key, separator, value = line.strip().partition("=")
            if separator and not key.startswith("#"):
                values[key.strip()] = value.strip().strip("'\"")
    values.update(os.environ)  # Compose gives the shell the same precedence.
    return values


class Checks:
    def __init__(self, base, demo_password):
        self.base = base
        self.demo_password = demo_password

    def call(self, client, path, expected, data=None, headers=None):
        request = urllib.request.Request(self.base + path, data=data, headers=headers or {})
        try:
            with client.open(request, timeout=15) as response:
                status, location, body = response.status, response.headers.get("Location"), response.read()
        except urllib.error.HTTPError as response:
            status, location, body = response.code, response.headers.get("Location"), response.read()
        except (urllib.error.URLError, OSError) as failure:
            raise NotReady(f"{path}: {getattr(failure, 'reason', failure)}") from None
        if status in TRANSIENT:
            raise NotReady(f"{path}: HTTP {status}")
        if status != expected:
            raise Fault(f"{path}: expected HTTP {expected}, received {status}")
        return location, body.decode("utf-8", "replace")

    def browser_login(self, email, password):
        client = urllib.request.build_opener(
            NoRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        _, page = self.call(client, "/login", 200)
        token = CSRF.search(page)
        if not token:
            raise Fault("/login: the sign-in form has no CSRF token")
        form = urllib.parse.urlencode({"username": email, "password": password, "_csrf": token.group(1)}).encode()
        location, _ = self.call(client, "/login", 302, form)
        if location.endswith("/login?unavailable"):
            raise NotReady("browser sign-in: Identity is unavailable to the frontend")
        return client, location

    def run(self):
        client = urllib.request.build_opener(NoRedirect())
        self.call(client, "/actuator/health", 200)
        self.call(client, "/", 200)                                     # Frontend reads the Assets catalogue.
        self.call(client, "/chargers", 200)                             # Frontend searches Assets.
        self.call(client, "/api/assets/catalog/categories", 200)        # Gateway to Assets.
        unknown = {"email": "readiness-check@urbanfix.invalid", "password": "not-a-real-account"}
        self.call(client, "/api/auth/login", 401, json.dumps(unknown).encode(),
                  {"Content-Type": "application/json"})                 # Gateway to Identity.
        self.call(client, "/api/incidents", 401,
                  headers={"Authorization": "Bearer readiness-check"})  # Gateway to Incidents to Identity.
        _, location = self.browser_login(unknown["email"], unknown["password"])
        if not location.endswith("/login?error"):                       # Frontend to Identity.
            raise Fault(f"browser sign-in: an unknown account was sent to {location}")
        if not self.demo_password:
            return
        for role in ROLES:
            client, location = self.browser_login(f"{role}@urbanfix.test", self.demo_password)
            if not location.endswith("/overview"):
                raise Fault(f"demo {role}: sign-in was rejected. Check URBANFIX_DEMO_PASSWORD and the account status")
            _, page = self.call(client, "/overview", 200)
            if role == "admin" and 'data-status="UNAVAILABLE"' in page:
                raise NotReady("administrator overview: a service has no ready instance")


def main():
    values = settings()
    base = values.get("URBANFIX_BASE_URL") or f"http://127.0.0.1:{values.get('URBANFIX_PORT') or 8080}"
    demo = (values.get("URBANFIX_DEMO_ENABLED") or "true").lower() == "true"
    password = values.get("URBANFIX_DEMO_PASSWORD") if demo else None
    limit = float(values.get("URBANFIX_READY_TIMEOUT") or 120)
    checks = Checks(base.rstrip("/"), password)
    started = time.monotonic()
    passes, delayed, last = 0, 0, None
    while passes < 2:
        try:
            checks.run()
            passes += 1
            continue
        except NotReady as pending:
            passes, delayed, last = 0, delayed + 1, str(pending)
        except Fault as fault:
            print(f"UrbanFix is running, but a check failed: {fault}", file=sys.stderr)
            return 1
        elapsed = time.monotonic() - started
        print(f"  Not ready after {elapsed:.0f}s: {last}", flush=True)
        if elapsed > limit:
            print(f"UrbanFix did not become ready within {limit:.0f}s. Last failure: {last}", file=sys.stderr)
            return 1
        time.sleep(2)
    scope = "including the five demo roles" if password else "without demo accounts"
    print(f"Gateway checks passed twice in a row, {scope} ({time.monotonic() - started:.1f}s, {delayed} delayed attempts).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
