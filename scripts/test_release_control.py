"""Release safety checks with fake provider responses; never contact GitHub or Render."""
import copy
import unittest
from unittest.mock import patch
import release_control as release


def manifest():
    refs = {key: {"repository": repo, "sha": "a" * 40} for key, repo in release.REPOSITORIES.items()}
    return {"schema": 1, "refs": refs, "contract": "0.8.0", "run_id": "12", "run_attempt": 1,
            "candidate_id": release.candidate_id(refs, "0.8.0")}


class ReleaseSafetyTests(unittest.TestCase):
    def test_rejects_moving_refs_and_shell_input(self):
        for value in ["main", "v0.8", "abc", "a" * 40 + ";echo bad", "A" * 40]:
            with self.subTest(value=value), self.assertRaises(ValueError):
                release.require_sha(value)

    def test_manifest_rejects_tampering_and_other_repositories(self):
        value = manifest()
        release.validate_candidate(value)
        for change in [lambda x: x["refs"]["web"].update(sha="b" * 40),
                       lambda x: x["refs"]["web"].update(repository="outside/repo")]:
            changed = copy.deepcopy(value)
            change(changed)
            with self.assertRaises(ValueError):
                release.validate_candidate(changed)

    def test_gate_rejects_failed_wrong_workflow_and_wrong_attempt(self):
        run = {"repository": {"full_name": "UPC-X/upcx-api"}, "path": ".github/workflows/integration.yml",
               "status": "completed", "conclusion": "success", "event": "workflow_dispatch", "head_branch": "main", "id": 12, "run_attempt": 1}
        release.verify_run(run, "UPC-X/upcx-api", ".github/workflows/integration.yml")
        release.verify_provenance(manifest(), run)
        for field, value in [("conclusion", "failure"), ("path", ".github/workflows/other.yml"), ("event", "pull_request"), ("head_branch", "feature/unchecked")]:
            with self.subTest(field=field), self.assertRaises(ValueError):
                release.verify_run({**run, field: value}, "UPC-X/upcx-api", ".github/workflows/integration.yml")
        with self.assertRaises(ValueError):
            release.verify_provenance(manifest(), {**run, "run_attempt": 2})
        release.verify_run({**run, "path": ".github/workflows/deploy.yml", "event": "workflow_run"},
                           "UPC-X/upcx-api", ".github/workflows/deploy.yml", ("workflow_dispatch", "workflow_run"))
        with self.assertRaises(ValueError):
            release.verify_run({**run, "event": "workflow_run"}, "UPC-X/upcx-api", ".github/workflows/integration.yml")

    def test_production_cannot_promote_another_candidate(self):
        value = manifest()
        receipt = {"schema": 1, "environment": "staging", "candidate_id": value["candidate_id"], "refs": value["refs"],
                   "run_id": "30", "run_attempt": 1, "deploys": {"api": "dep-a", "web": "dep-w"}}
        run = {"id": 30, "run_attempt": 1}
        release.verify_staging(receipt, value, run)
        with self.assertRaises(ValueError):
            release.verify_staging({**receipt, "candidate_id": "other"}, value, run)

    @patch.object(release, "request")
    def test_exact_sha_is_sent_and_confirmed(self, request):
        request.side_effect = [
            {"repo": "https://github.com/UPC-X/upcx-api.git", "autoDeploy": "no", "name": "upcx-api"},
            {"id": "dep-123"}, {"commit": {"id": "a" * 40}, "status": "live"}]
        self.assertEqual("dep-123", release.deploy_service("srv-api", "a" * 40, "UPC-X/upcx-api", "synthetic", expected_name="upcx-api"))
        self.assertEqual("a" * 40, request.call_args_list[1].args[2]["commitId"])

    @patch.object(release, "request")
    def test_auto_deploy_and_commit_mismatch_stop_release(self, request):
        request.return_value = {"repo": "https://github.com/UPC-X/upcx-api.git", "autoDeploy": "yes"}
        with self.assertRaises(ValueError):
            release.deploy_service("srv-api", "a" * 40, "UPC-X/upcx-api", "synthetic")
        self.assertEqual(1, request.call_count)
        request.return_value = {"repo": "https://github.com/UPC-X/upcx-api.git", "autoDeploy": "no", "name": "upcx-api"}
        with self.assertRaises(ValueError):
            release.deploy_service("srv-api", "a" * 40, "UPC-X/upcx-api", "synthetic", expected_name="upcx-api-staging")
        self.assertEqual(2, request.call_count)
        request.side_effect = [{"repo": "https://github.com/UPC-X/upcx-api.git", "autoDeploy": "no"},
                               {"id": "dep-123"}, {"commit": {"id": "b" * 40}, "status": "live"}]
        with self.assertRaises(ValueError):
            release.deploy_service("srv-api", "a" * 40, "UPC-X/upcx-api", "synthetic")


if __name__ == "__main__":
    unittest.main()
