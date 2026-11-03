import unittest
from verify_ci import successful_run


class ExactCiTests(unittest.TestCase):
    def setUp(self):
        self.sha = "a" * 40
        self.run = {"id": 1, "repository": {"full_name": "UPC-X/upcx-api"}, "head_sha": self.sha,
                    "path": ".github/workflows/ci.yml", "event": "push", "head_branch": "develop",
                    "status": "completed", "conclusion": "success"}

    def test_accepts_only_matching_successful_ci(self):
        for event in ("push", "workflow_dispatch"):
            self.assertEqual(successful_run([{**self.run, "event": event}], "UPC-X/upcx-api", self.sha)["id"], 1)
        for field, value in (("head_sha", "b" * 40), ("event", "pull_request"), ("status", "in_progress"),
                             ("conclusion", "failure"), ("head_branch", "feature/untrusted"),
                             ("path", ".github/workflows/other.yml"), ("repository", {"full_name": "other/repo"})):
            with self.subTest(field=field), self.assertRaises(ValueError):
                successful_run([{**self.run, field: value}], "UPC-X/upcx-api", self.sha)


if __name__ == "__main__":
    unittest.main()
