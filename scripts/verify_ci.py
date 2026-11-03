#!/usr/bin/env python3
"""Reuse successful CI only for the exact, published commit being integrated."""
import argparse
import os
from urllib.parse import urlencode
from release_control import REPOSITORIES, require_sha, request


def successful_run(runs, repository, sha):
    require_sha(sha)
    for run in runs:
        if (run.get("repository", {}).get("full_name") == repository
                and run.get("head_sha") == sha
                and run.get("path", "").split("@", 1)[0] == ".github/workflows/ci.yml"
                and run.get("event") in ("push", "workflow_dispatch")
                and run.get("head_branch") in ("main", "develop")
                and run.get("status") == "completed" and run.get("conclusion") == "success"):
            return run
    raise ValueError(f"No successful CI for exact commit in {repository}; run CI before preparing a candidate")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("api_sha", type=require_sha)
    parser.add_argument("web_sha", type=require_sha)
    parser.add_argument("mobile_sha", type=require_sha)
    args = parser.parse_args()
    for key, repo in REPOSITORIES.items():
        sha = getattr(args, key + "_sha")
        token = os.environ["GH_TOKEN"] if key == "api" else os.environ["REPOS_READ_TOKEN"]
        query = urlencode({"head_sha": sha, "status": "success", "per_page": 100})
        result = request(f"https://api.github.com/repos/{repo}/actions/workflows/ci.yml/runs?{query}", token)
        run = successful_run(result.get("workflow_runs", []), repo, sha)
        print(f"{repo} {sha}: CI run {run['id']} succeeded")


if __name__ == "__main__":
    main()
