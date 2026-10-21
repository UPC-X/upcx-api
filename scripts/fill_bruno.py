"""Add a Bruno request for every OpenAPI operation that does not already have one."""
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parent.parent
document = json.loads((root / "docs" / "openapi.json").read_text(encoding="utf-8"))
folder = root / "bruno"
existing = "\n".join(path.read_text(encoding="utf-8") for path in folder.glob("*.bru"))
seq = 100
for path, methods in document["paths"].items():
    for method, operation in methods.items():
        if method not in ("get", "post", "put", "delete"):
            continue
        url = "{{baseUrl}}" + path
        if url in existing or path in existing:
            continue
        name = operation["operationId"]
        secured = bool(operation.get("security", document.get("security")))
        body = "json" if method in ("post", "put") else "none"
        lines = [
            "meta {",
            f"  name: {name}",
            "  type: http",
            f"  seq: {seq}",
            "}",
            f"{method} {{",
            f"  url: {url}",
            f"  body: {body}",
            "  auth: " + ("bearer" if secured else "none"),
            "}",
        ]
        if method in ("post", "put"):
            lines += ["body:json {", "  {}", "}"]
        if secured:
            lines += ["auth:bearer {", "  token: {{token}}", "}"]
        lines += ["headers {", "  X-UPCX-Client: mobile", "}", ""]
        (folder / f"{name}.bru").write_text("\n".join(lines), encoding="utf-8")
        seq += 1
        existing += "\n" + url
print("next", seq)
