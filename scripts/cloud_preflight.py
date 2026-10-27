#!/usr/bin/env python3
"""Read-only credential preflight. Fixed GET endpoints; no deployment, WIF or account enumeration."""
import json
import os
import re
import sys
import urllib.error
import urllib.request


class PreflightError(Exception):
    """A safe diagnostic that never contains a provider body, URL, header or credential."""


class RejectRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise PreflightError("redirect refused for authenticated request")


def get_json(url, token, provider, opener=None):
    if not token or not token.strip():
        raise PreflightError("required credential is not configured")
    # The caller supplies only hardcoded hosts and validated service IDs. There is no arbitrary URL input.
    if not url.startswith(("https://api.github.com/repos/UPC-X/", "https://api.render.com/v1/services/")):
        raise PreflightError("endpoint is outside the preflight allowlist")
    headers = {"Authorization": "Bearer " + token, "Accept": "application/json", "User-Agent": "upcx-read-only-preflight"}
    if provider == "GitHub":
        headers.update({"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    request = urllib.request.Request(url, headers=headers, method="GET")
    client = opener or urllib.request.build_opener(RejectRedirects())
    try:
        with client.open(request, timeout=20) as response:
            # A malicious or broken endpoint must not cause unbounded reads or verbose JSON diagnostics.
            data = response.read(1_048_577)
        if len(data) > 1_048_576:
            raise PreflightError("provider response exceeded the preflight limit")
        value = json.loads(data)
        if not isinstance(value, dict):
            raise PreflightError("unexpected provider response format")
        return value
    except PreflightError:
        raise
    except urllib.error.HTTPError as error:
        raise PreflightError("HTTP " + str(error.code)) from None
    except (urllib.error.URLError, TimeoutError, OSError):
        raise PreflightError("network request failed") from None
    except (ValueError, UnicodeError):
        raise PreflightError("provider response was not valid JSON") from None
    except Exception:
        # urllib/header/client errors can include secrets in their repr; never echo the exception.
        raise PreflightError("authenticated request failed") from None


def check_contents(repository, filename, token, opener=None):
    if (repository, filename) not in {("upcx-web", "package.json"), ("upcx-mobile", "pubspec.yaml")}:
        raise PreflightError("unexpected repository content check")
    value = get_json(f"https://api.github.com/repos/UPC-X/{repository}/contents/{filename}?ref=main",
                     token, "GitHub", opener)
    if value.get("type") != "file" or value.get("path") != filename or not re.fullmatch(r"[0-9a-f]{40}", value.get("sha", "")):
        raise PreflightError("content metadata did not match the expected file")
    # Access to Contents is verified without decoding, executing or printing the file content.


def check_service(service_id, component, token, opener=None):
    expected = {
        "api": ("upcx-api", "UPC-X/upcx-api", "web_service"),
        "web": ("upcx-web", "UPC-X/upcx-web", "static_site"),
    }
    if component not in expected:
        raise PreflightError("unexpected service component")
    if not re.fullmatch(r"(?:srv|sit)-[A-Za-z0-9-]+", service_id or ""):
        raise PreflightError("configured production service ID is missing or invalid")
    value = get_json("https://api.render.com/v1/services/" + service_id, token, "Render", opener)
    name, repository, kind = expected[component]
    if value.get("id") != service_id:
        raise PreflightError("service ID did not match configuration")
    if value.get("name") != name:
        raise PreflightError("service name did not match the expected production service")
    repo = value.get("repo")
    if not isinstance(repo, str) or repo.rstrip("/").removesuffix(".git").lower() != ("https://github.com/" + repository).lower():
        raise PreflightError("service repository did not match the expected repository")
    if value.get("type") != kind:
        raise PreflightError("service type did not match the expected component")
    if value.get("branch") != "main":
        raise PreflightError("service branch is not main")
    if value.get("autoDeploy") not in {"yes", "no"} or value.get("suspended") not in {"suspended", "not_suspended"}:
        raise PreflightError("unexpected deployment or suspension metadata")
    # Only these five validated nonsecret fields are returned for logging.
    return {"id": service_id, "name": name, "branch": "main", "autodeploy": value["autoDeploy"], "suspended": value["suspended"]}


def main(environ=None, opener=None):
    settings = os.environ if environ is None else environ
    failures = 0
    for repository, filename in [("upcx-web", "package.json"), ("upcx-mobile", "pubspec.yaml")]:
        label = "GitHub " + repository + " Contents"
        try:
            check_contents(repository, filename, settings.get("REPOS_READ_TOKEN", ""), opener)
            print(label + ": access verified (file content omitted)")
        except PreflightError as error:
            print(label + ": " + str(error))
            failures += 1
    for component in ("api", "web"):
        label = "Render production " + component
        try:
            value = check_service(settings.get("PRODUCTION_RENDER_" + component.upper() + "_SERVICE_ID", ""),
                                  component, settings.get("STAGING_RENDER_API_KEY", ""), opener)
            print(label + ": " + " ".join(key + "=" + item for key, item in value.items()))
            if value["autodeploy"] == "yes":
                print("NOTICE: production " + component + " auto-deploy is active; main changes may deploy outside the promotion workflow.")
        except PreflightError as error:
            print(label + ": " + str(error))
            failures += 1
    print("Read-only preflight: " + ("PASSED" if not failures else "FAILED") + "; no deployment, WIF, environment reads or cloud writes performed.")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
