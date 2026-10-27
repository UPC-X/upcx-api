"""Read-only preflight tests. No requests leave this process."""
from contextlib import redirect_stdout
import io
import json
import unittest
import urllib.error
import urllib.request

import cloud_preflight as preflight


SECRET = "synthetic-credential-MUST-NOT-APPEAR"
CONTENT = "private-remote-file-MUST-NOT-APPEAR"


class Response:
    def __init__(self, value):
        self.value = value

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self, limit):
        return json.dumps(self.value).encode()[:limit]


class FakeClient:
    def __init__(self, values):
        self.values = iter(values)
        self.requests = []

    def open(self, request, timeout):
        self.requests.append(request)
        result = next(self.values)
        if isinstance(result, Exception):
            raise result
        return Response(result)


def content(filename):
    return {"type": "file", "path": filename, "sha": "a" * 40, "content": CONTENT}


def service(component):
    return {"id": "srv-" + component, "name": "upcx-" + component,
            "repo": "https://github.com/UPC-X/upcx-" + component + ".git",
            "type": "web_service" if component == "api" else "static_site", "branch": "main",
            "autoDeploy": "yes", "suspended": "not_suspended", "unrelatedPrivateField": SECRET}


def settings():
    return {"REPOS_READ_TOKEN": SECRET, "STAGING_RENDER_API_KEY": SECRET,
            "PRODUCTION_RENDER_API_SERVICE_ID": "srv-api", "PRODUCTION_RENDER_WEB_SERVICE_ID": "srv-web"}


class PreflightTests(unittest.TestCase):
    def test_only_four_fixed_gets_and_selected_metadata_are_logged(self):
        client = FakeClient([content("package.json"), content("pubspec.yaml"), service("api"), service("web")])
        output = io.StringIO()
        with redirect_stdout(output):
            self.assertEqual(0, preflight.main(settings(), client))
        self.assertEqual(4, len(client.requests))
        self.assertTrue(all(request.get_method() == "GET" and request.data is None for request in client.requests))
        self.assertEqual([
            "https://api.github.com/repos/UPC-X/upcx-web/contents/package.json?ref=main",
            "https://api.github.com/repos/UPC-X/upcx-mobile/contents/pubspec.yaml?ref=main",
            "https://api.render.com/v1/services/srv-api", "https://api.render.com/v1/services/srv-web",
        ], [request.full_url for request in client.requests])
        self.assertIn("NOTICE: production api auto-deploy is active", output.getvalue())
        self.assertIn("PASSED", output.getvalue())
        self.assertNotIn(SECRET, output.getvalue())
        self.assertNotIn(CONTENT, output.getvalue())
        self.assertNotIn("unrelatedPrivateField", output.getvalue())

    def test_service_identity_type_branch_and_log_metadata_are_validated(self):
        for key, value in [("id", "srv-other"), ("name", SECRET), ("repo", "https://example.test/private"),
                           ("type", "private_service"), ("branch", "develop"),
                           ("autoDeploy", SECRET), ("suspended", SECRET)]:
            with self.subTest(key=key), self.assertRaises(preflight.PreflightError) as error:
                preflight.check_service("srv-api", "api", SECRET, FakeClient([{**service("api"), key: value}]))
            self.assertNotIn(SECRET, str(error.exception))

    def test_missing_credentials_and_unsafe_ids_fail_without_request(self):
        for service_id in ["", "srv-api/../../env-vars", "https://example.test", "srv-api\n::error::"]:
            client = FakeClient([])
            with self.subTest(service_id=service_id), self.assertRaises(preflight.PreflightError):
                preflight.check_service(service_id, "api", SECRET, client)
            self.assertEqual([], client.requests)
        with self.assertRaises(preflight.PreflightError):
            preflight.check_contents("upcx-web", "package.json", "", FakeClient([]))

    def test_contents_requires_expected_file_metadata_without_decoding(self):
        for changed in [{"type": "symlink"}, {"path": "other.json"}, {"sha": "main"}]:
            with self.subTest(changed=changed), self.assertRaises(preflight.PreflightError):
                preflight.check_contents("upcx-web", "package.json", SECRET,
                                         FakeClient([{**content("package.json"), **changed}]))

    def test_http_and_unexpected_client_errors_do_not_leak_bodies_headers_or_tokens(self):
        errors = [urllib.error.HTTPError("https://example.test/" + SECRET, 403, SECRET,
                                        {"Private-Header": SECRET}, io.BytesIO(CONTENT.encode())),
                  urllib.error.URLError(SECRET), ValueError(SECRET), RuntimeError(SECRET)]
        for error in errors:
            output = io.StringIO()
            with self.subTest(kind=type(error).__name__), redirect_stdout(output):
                client = FakeClient([error, content("pubspec.yaml"), service("api"), service("web")])
                self.assertEqual(1, preflight.main(settings(), client))
            self.assertNotIn(SECRET, output.getvalue())
            self.assertNotIn(CONTENT, output.getvalue())
            if isinstance(error, urllib.error.HTTPError):
                self.assertIn("HTTP 403", output.getvalue())

    def test_redirect_is_rejected_before_credentials_can_be_forwarded(self):
        request = urllib.request.Request("https://api.render.com/v1/services/srv-api",
                                         headers={"Authorization": "Bearer " + SECRET})
        with self.assertRaises(preflight.PreflightError) as error:
            preflight.RejectRedirects().redirect_request(request, None, 302, SECRET,
                                                       {"Location": "https://example.test/" + SECRET},
                                                       "https://example.test/" + SECRET)
        self.assertNotIn(SECRET, str(error.exception))


if __name__ == "__main__":
    unittest.main()
