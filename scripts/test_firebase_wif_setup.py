"""Validate QA identity restrictions without contacting Google Cloud."""
import unittest
from unittest.mock import patch
import firebase_wif_setup as setup


class FirebaseIdentityTests(unittest.TestCase):
    def test_restricts_federation_to_repository_owner_main_and_distribution_workflow(self):
        commands, values = setup.configuration()
        provider = commands[3]
        condition = next(value for value in provider if value.startswith("--attribute-condition="))
        for expected in [setup.REPOSITORY_ID, setup.OWNER_ID, "refs/heads/main", ".github/workflows/distribute-android.yml@refs/heads/main"]:
            self.assertIn(expected, condition)
        self.assertTrue(values["QA_GCP_WORKLOAD_IDENTITY_PROVIDER"].startswith("projects/261953097015/"))
        self.assertTrue(any("--role=roles/firebaseappdistro.admin" in command for command in commands))
        self.assertFalse(any("keys" in command or "roles/owner" in command for command in commands))

    def test_refuses_a_different_project_number_before_mutating(self):
        commands, _ = setup.configuration()
        with patch.object(setup, "run", return_value="123\n") as run, self.assertRaises(ValueError):
            setup.apply(setup.PROJECT, setup.PROJECT_NUMBER, commands)
        self.assertEqual(1, run.call_count)


if __name__ == "__main__":
    unittest.main()
