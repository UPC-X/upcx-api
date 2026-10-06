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


if __name__ == '__main__':
    check_document()
