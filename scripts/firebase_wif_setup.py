#!/usr/bin/env python3
"""Prepare QA-only GitHub OIDC authentication. Preview by default; --apply needs the project owner in Cloud Shell."""
import argparse
import json
import re
import shlex
import subprocess

PROJECT = "upc-x-4aaaa"
PROJECT_NUMBER = "261953097015"
REPOSITORY_ID = "1371882558"
OWNER_ID = "323382821"
POOL = "github-upcx-qa"
PROVIDER = "github-main"


def configuration(project=PROJECT, number=PROJECT_NUMBER):
    if not re.fullmatch(r"[a-z][a-z0-9-]{4,28}[a-z0-9]", project) or not re.fullmatch(r"[0-9]+", number):
        raise ValueError("Use a valid project ID and numeric project number")
    service = "upcx-qa-distributor@" + project + ".iam.gserviceaccount.com"
    condition = (f"attribute.repository_owner_id == '{OWNER_ID}' && "
                 f"attribute.repository_id == '{REPOSITORY_ID}' && "
                 "attribute.ref == 'refs/heads/main' && "
                 "attribute.workflow_ref == 'UPC-X/upcx-api/.github/workflows/distribute-android.yml@refs/heads/main'")
    mapping = {"google.subject": "assertion.sub", "attribute.repository_id": "assertion.repository_id",
               "attribute.repository_owner_id": "assertion.repository_owner_id", "attribute.ref": "assertion.ref",
               "attribute.workflow_ref": "assertion.workflow_ref"}
    provider = f"projects/{number}/locations/global/workloadIdentityPools/{POOL}/providers/{PROVIDER}"
    commands = [
        ["gcloud", "services", "enable", "iam.googleapis.com", "iamcredentials.googleapis.com", "sts.googleapis.com",
         "firebaseappdistribution.googleapis.com", "--project=" + project],
        ["gcloud", "iam", "service-accounts", "create", "upcx-qa-distributor", "--display-name=UPC-X QA distribution", "--project=" + project],
        ["gcloud", "iam", "workload-identity-pools", "create", POOL, "--location=global", "--display-name=UPC-X QA GitHub", "--project=" + project],
        ["gcloud", "iam", "workload-identity-pools", "providers", "create-oidc", PROVIDER, "--location=global",
         "--workload-identity-pool=" + POOL, "--issuer-uri=https://token.actions.githubusercontent.com",
         "--attribute-mapping=" + ",".join(key + "=" + value for key, value in mapping.items()),
         "--attribute-condition=" + condition, "--project=" + project],
        ["gcloud", "projects", "add-iam-policy-binding", project, "--member=serviceAccount:" + service,
         "--role=roles/firebaseappdistro.admin", "--condition=None"],
        ["gcloud", "iam", "service-accounts", "add-iam-policy-binding", service,
         f"--member=principalSet://iam.googleapis.com/projects/{number}/locations/global/workloadIdentityPools/{POOL}/attribute.repository_id/{REPOSITORY_ID}",
         "--role=roles/iam.workloadIdentityUser", "--project=" + project],
    ]
    return commands, {"QA_GCP_WORKLOAD_IDENTITY_PROVIDER": provider, "QA_FIREBASE_SERVICE_ACCOUNT": service}


def run(command, capture=False):
    return subprocess.run(command + ["--quiet"], check=True, text=True,
                          stdout=subprocess.PIPE if capture else subprocess.DEVNULL).stdout


def apply(project, number, commands):
    actual = run(["gcloud", "projects", "describe", project, "--format=value(projectNumber)"], capture=True).strip()
    if actual != number:
        raise ValueError("The project number differs from the Firebase app supplied by its owner")
    run(commands[0])
    # Only create dedicated resources when absent. Do not silently modify an existing provider's trust policy.
    descriptions = [
        ["gcloud", "iam", "service-accounts", "describe", "upcx-qa-distributor@" + project + ".iam.gserviceaccount.com", "--project=" + project],
        ["gcloud", "iam", "workload-identity-pools", "describe", POOL, "--location=global", "--project=" + project],
        ["gcloud", "iam", "workload-identity-pools", "providers", "describe", PROVIDER, "--location=global", "--workload-identity-pool=" + POOL, "--project=" + project],
    ]
    for describe, create in zip(descriptions, commands[1:4]):
        existing = subprocess.run(describe + ["--format=json", "--quiet"], capture_output=True, text=True)
        if existing.returncode == 0:
            data = json.loads(existing.stdout)
            if "create-oidc" in create:
                condition = next(value.split("=", 1)[1] for value in create if value.startswith("--attribute-condition="))
                if (data.get("attributeCondition") != condition
                        or data.get("oidc", {}).get("issuerUri") != "https://token.actions.githubusercontent.com"
                        or data.get("attributeMapping", {}) != dict(value.split("=", 1) for value in next(
                            item.split("=", 1)[1] for item in create if item.startswith("--attribute-mapping=")).split(","))):
                    raise ValueError("An existing provider has different trust rules; inspect it before continuing")
        elif "NOT_FOUND" in existing.stderr or "not found" in existing.stderr.lower() or "does not exist" in existing.stderr.lower():
            run(create)
        else:
            raise RuntimeError("Cannot inspect the dedicated IAM resource; check your owner permissions before retrying")
    for command in commands[4:]:
        run(command)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", default=PROJECT)
    parser.add_argument("--project-number", default=PROJECT_NUMBER)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    commands, variables = configuration(args.project, args.project_number)
    if args.apply:
        apply(args.project, args.project_number, commands)
        print("QA workload identity configured; no service-account key or tester notification created.")
    else:
        print("PREVIEW: no cloud changes. Run with --apply as project owner in Cloud Shell to configure QA identity.")
        for command in commands:
            print(shlex.join(command))
    print(json.dumps(variables, indent=2))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        raise SystemExit(str(error)) from None
