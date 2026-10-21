#!/usr/bin/env python3
"""Validate OpenAPI structure and actual API JSON using the published schemas."""
import copy
import json
import re
from decimal import Decimal
from pathlib import Path
from jsonschema import Draft4Validator, FormatChecker
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT4

DOCUMENT = json.loads((Path(__file__).resolve().parent.parent/'docs/openapi.json').read_text(encoding='utf-8'), parse_float=Decimal)
DOCUMENT_URI = 'urn:upcx:openapi'


def json_schema(value):
    if isinstance(value, list):
        return [json_schema(v) for v in value]
    if not isinstance(value, dict):
        return value
    result = {k: json_schema(v) for k, v in value.items() if k != 'nullable'}
    if '$ref' in result and result['$ref'].startswith('#/'):
        result['$ref'] = DOCUMENT_URI+result['$ref']
    if value.get('nullable'):
        return {'anyOf': [result, {'type': 'null'}]}
    return result


NORMALIZED = json_schema(DOCUMENT)
REGISTRY = Registry().with_resource(DOCUMENT_URI, Resource(NORMALIZED, DRAFT4))


def validate_response(path, method, status, payload):
    path = path.split('?', 1)[0]
    for template, methods in DOCUMENT['paths'].items():
        expression = re.sub(r'\{[^}]+\}', '[^/]+', template)
        if re.fullmatch(expression, path) and method.lower() in methods:
            response = methods[method.lower()]['responses'].get(str(status))
            if response is None:
                raise AssertionError(f'Undocumented status {method} {template}: {status}')
            content = response.get('content', {})
            if 'application/json' not in content:
                return
            schema = json_schema(copy.deepcopy(content['application/json']['schema']))
            exact_payload = json.loads(json.dumps(payload), parse_float=Decimal)
            Draft4Validator(schema, registry=REGISTRY, format_checker=FormatChecker()).validate(exact_payload)
            return
    raise AssertionError(f'Undocumented operation: {method} {path}')


def check_document():
    operation_ids = set()
    for path, methods in DOCUMENT['paths'].items():
        for method, operation in methods.items():
            if method not in ('get', 'post', 'put', 'delete', 'patch'):
                continue
            name = operation['operationId']
            assert name not in operation_ids, name
            operation_ids.add(name)
            for status, response in operation['responses'].items():
                if status.startswith('2'):
                    assert response.get('content'), (method, path, status)
    def refs(node):
        if isinstance(node, dict):
            if '$ref' in node:
                ref = node['$ref']
                assert ref.startswith('#/'), ref
                target = DOCUMENT
                for part in ref[2:].split('/'):
                    target = target[part.replace('~1', '/').replace('~0', '~')]
            for value in node.values():
                refs(value)
        elif isinstance(node, list):
            for value in node:
                refs(value)
    refs(DOCUMENT)
    for schema in NORMALIZED['components']['schemas'].values():
        Draft4Validator.check_schema(schema)
    print(f'PASS: OpenAPI references and {len(operation_ids)} operation schemas.')


BRUNO = Path(__file__).resolve().parent.parent/'bruno'
# Requests outside the contract that the collection keeps on purpose.
BRUNO_EXTRA = {('get', '/actuator/health')}


def check_bruno():
    """The local collection holds exactly one request per contract operation."""
    operations = {}
    for template, methods in DOCUMENT['paths'].items():
        for method in methods:
            if method in ('get', 'post', 'put', 'delete', 'patch'):
                parts = re.split(r'\{[^}]+\}', template)
                expression = r'(?:\{\{\w+\}\}|[^/{}]+)'.join(re.escape(part) for part in parts)
                operations[(method, template)] = (re.compile(expression), [])
    for request in sorted(BRUNO.rglob('*.bru')):
        found = re.search(r'^(get|post|put|delete|patch) \{\s*url: \{\{baseUrl\}\}(\S+)', request.read_text(encoding='utf-8'), re.MULTILINE)
        if found is None:
            continue
        method, url = found.group(1), found.group(2).split('?', 1)[0]
        if (method, url) in BRUNO_EXTRA:
            continue
        assert url.startswith('/api/'), f'{request.name}: {url} is outside /api'
        matches = [key for key, (expression, _) in operations.items() if key[0] == method and expression.fullmatch(url[len('/api'):])]
        assert len(matches) == 1, f'{request.name}: {method.upper()} {url} matches {matches}'
        operations[matches[0]][1].append(request.name)
    missing = [f'{m.upper()} {t}' for (m, t), (_, found) in operations.items() if not found]
    repeated = {f'{m.upper()} {t}': found for (m, t), (_, found) in operations.items() if len(found) > 1}
    assert not missing, f'Bruno lacks {missing}'
    assert not repeated, f'Bruno repeats {repeated}'
    print(f'PASS: Bruno has one request for each of the {len(operations)} operations.')


if __name__ == '__main__':
    check_document()
    check_bruno()
