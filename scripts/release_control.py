#!/usr/bin/env python3
"""Release provenance and exact-commit deployment. No network call without an explicit subcommand.

Only synthetic-test manifests and deployment IDs are written; tokens stay in environment variables.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
import urllib.error
import urllib.request

REPOSITORIES = {"api": "UPC-X/upcx-api", "web": "UPC-X/upcx-web", "mobile": "UPC-X/upcx-mobile"}
SHA = re.compile(r"[0-9a-f]{40}\Z")


def require_sha(value):
    if not SHA.fullmatch(value):
        raise ValueError("Use a complete lowercase 40-character commit SHA, never a branch or tag")
    return value


def read(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def write(path, value):
    Path(path).parent.mkdir(parents=True, exist_ok=True)
    Path(path).write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def candidate_id(refs, contract):
    return hashlib.sha256(json.dumps({"refs": refs, "contract": contract}, sort_keys=True).encode()).hexdigest()


def validate_candidate(value):
    if value.get("schema") != 1 or set(value.get("refs", {})) != set(REPOSITORIES):
        raise ValueError("Invalid candidate manifest")
    for key, repository in REPOSITORIES.items():
        ref = value["refs"][key]
        if ref.get("repository") != repository:
            raise ValueError("Unexpected candidate repository")
        require_sha(ref.get("sha", ""))
    if not re.fullmatch(r"\d+\.\d+\.\d+", value.get("contract", "")):
        raise ValueError("Invalid contract version")
    if value.get("candidate_id") != candidate_id(value["refs"], value["contract"]):
        raise ValueError("Candidate digest mismatch")
    if not str(value.get("run_id", "")).isdigit() or int(value["run_id"]) < 1:
        raise ValueError("Missing integration run provenance")
    if not isinstance(value.get("run_attempt"), int) or value["run_attempt"] < 1:
        raise ValueError("Missing run attempt")
    return value


def create_candidate(root, run_id, run_attempt):
    refs = {}
    for key, repository in REPOSITORIES.items():
        sha = subprocess.check_output(["git", "-C", str(Path(root) / key), "rev-parse", "HEAD"], text=True).strip()
        refs[key] = {"repository": repository, "sha": require_sha(sha)}
    contract = read(Path(root) / "api/docs/openapi.json")["info"]["version"]
    return validate_candidate({"schema": 1, "refs": refs, "contract": contract,
                               "candidate_id": candidate_id(refs, contract),
                               "run_id": str(run_id), "run_attempt": int(run_attempt)})


def request(url, token=None, body=None):
    headers = {"Accept": "application/json", "User-Agent": "upcx-release"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=headers), timeout=45) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        # Do not print provider response bodies, headers, deploy hooks or credentials.
        raise RuntimeError(f"Provider request failed with HTTP {error.code}") from None


def verify_run(run, repository, workflow, allowed_events=("workflow_dispatch",)):
    if (run.get("repository", {}).get("full_name") != repository
            or run.get("path", "").split("@", 1)[0] != workflow
            or run.get("head_branch") != "main"
            or run.get("event") not in allowed_events
            or run.get("status") != "completed" or run.get("conclusion") != "success"):
        raise ValueError("Source must be a completed successful main run of the expected workflow/repository/event")
    return run


def verify_provenance(value, run):
    validate_candidate(value)
    if str(run["id"]) != value["run_id"] or run["run_attempt"] != value["run_attempt"]:
        raise ValueError("Artifact does not belong to the successful run attempt")


def verify_staging(receipt, value, run):
    if (receipt.get("schema") != 1 or receipt.get("environment") != "staging"
            or receipt.get("candidate_id") != value["candidate_id"]
            or receipt.get("refs") != value["refs"]
            or str(receipt.get("run_id")) != str(run["id"])
            or receipt.get("run_attempt") != run["run_attempt"]
            or set(receipt.get("deploys", {})) != {"api", "web"}
            or not all(receipt["deploys"].values())):
        raise ValueError("Production requires a successful staging receipt for the identical candidate")


def required(name):
    value = os.environ.get(name, "").strip()
    if not value:
        raise ValueError(f"Configure the target's repository secret/variable for {name}")
    return value


def deploy_service(service_id, sha, repository, token, timeout=1800, expected_name=None):
    if not re.fullmatch(r"(?:srv|sit)-[A-Za-z0-9-]+", service_id):
        raise ValueError("Unexpected Render service ID")
    base = "https://api.render.com/v1/services/" + service_id
    service = request(base, token)
    repo = service.get("repo", "").removesuffix(".git").lower()
    if repo != ("https://github.com/" + repository).lower():
        raise ValueError("Render service points to an unexpected repository")
    if expected_name and service.get("name") != expected_name:
        raise ValueError("Render service name does not match the selected target; check staging/production IDs")
    if service.get("autoDeploy") != "no":
        raise ValueError("Disable Render auto-deploys first; otherwise an untested commit could replace this release")
    deploy = request(base + "/deploys", token, {"commitId": require_sha(sha), "clearCache": "do_not_clear"})
    deploy_id = deploy["id"]
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        state = request(base + "/deploys/" + deploy_id, token)
        if state.get("commit", {}).get("id") != sha:
            raise ValueError("Render returned a different commit; release stopped")
        if state["status"] == "live":
            print(f"{repository}: exact tested commit is live ({deploy_id})")
            return deploy_id
        if state["status"] in {"build_failed", "update_failed", "pre_deploy_failed", "canceled", "deactivated"}:
            raise RuntimeError("Render deployment failed: " + state["status"])
        time.sleep(10)
    raise TimeoutError("Render did not finish in 30 minutes; inspect the deployment before retrying")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    refs = sub.add_parser("refs")
    refs.add_argument("shas", nargs=3)
    manifest = sub.add_parser("candidate")
    manifest.add_argument("--root", default=".")
    manifest.add_argument("--output", required=True)
    gate = sub.add_parser("gate")
    gate.add_argument("--candidate", required=True)
    gate.add_argument("--integration-run", required=True, type=int)
    gate.add_argument("--staging-run", type=int, default=0)
    gate.add_argument("--staging-receipt")
    gate.add_argument("--environment", required=True, choices=["staging", "production"])
    deploy = sub.add_parser("deploy")
    deploy.add_argument("--candidate", required=True)
    deploy.add_argument("--environment", required=True, choices=["staging", "production"])
    deploy.add_argument("--output", required=True)
    args = parser.parse_args()
    if args.command == "refs":
        for value in args.shas:
            require_sha(value)
        print("Three exact commit SHAs validated")
    elif args.command == "candidate":
        write(args.output, create_candidate(args.root, required("GITHUB_RUN_ID"), required("GITHUB_RUN_ATTEMPT")))
    elif args.command == "gate":
        value = validate_candidate(read(args.candidate))
        token = required("GH_TOKEN")
        repo = required("GITHUB_REPOSITORY")
        if repo != REPOSITORIES["api"]:
            raise ValueError("Release workflows must run in UPC-X/upcx-api")
        run = verify_run(request(f"https://api.github.com/repos/{repo}/actions/runs/{args.integration_run}", token),
                         repo, ".github/workflows/integration.yml")
        verify_provenance(value, run)
        if args.environment == "production":
            if not args.staging_receipt or args.staging_run < 1:
                raise ValueError("Production needs the staging workflow run ID and receipt")
            staging = verify_run(request(f"https://api.github.com/repos/{repo}/actions/runs/{args.staging_run}", token),
                                 repo, ".github/workflows/deploy.yml", ("workflow_dispatch", "workflow_run"))
            verify_staging(read(args.staging_receipt), value, staging)
        print("Release provenance passed: " + value["candidate_id"])
    else:
        value = validate_candidate(read(args.candidate))
        token = required("RENDER_API_KEY")
        api_origin = required("API_ORIGIN").rstrip("/")
        web_origin = required("WEB_ORIGIN").rstrip("/")
        for origin in (api_origin, web_origin):
            if not re.fullmatch(r"https://[A-Za-z0-9.-]+", origin):
                raise ValueError("Release origins must be explicit HTTPS origins")
        deploys = {}
        for key in ("api", "web"):
            expected_name = "upcx-" + key + ("-staging" if args.environment == "staging" else "")
            deploys[key] = deploy_service(required("RENDER_" + key.upper() + "_SERVICE_ID"),
                                         value["refs"][key]["sha"], REPOSITORIES[key], token,
                                         expected_name=expected_name)
        if request(api_origin + "/actuator/health/readiness").get("status") != "UP":
            raise RuntimeError("Post-deploy readiness failed")
        if request(web_origin + "/config.json").get("apiBase", "").rstrip("/") != api_origin:
            raise RuntimeError("Web runtime configuration points to a different API")
        write(args.output, {"schema": 1, "environment": args.environment,
                            "candidate_id": value["candidate_id"], "refs": value["refs"], "deploys": deploys,
                            "run_id": required("GITHUB_RUN_ID"),
                            "run_attempt": int(required("GITHUB_RUN_ATTEMPT"))})


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, TimeoutError, KeyError) as error:
        raise SystemExit(str(error)) from None
