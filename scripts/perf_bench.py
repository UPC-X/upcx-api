#!/usr/bin/env python3
"""Synthetic local benchmark. --image creates and removes an isolated database and a 0.1 CPU / 512 MB API.

Remote reads require --allow-remote, PERF_EMAIL and PERF_PASSWORD. Seeding is exclusively local.
No account, token, password or provider response body is included in the report.
"""
import argparse
import base64
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import statistics
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

PNG = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC')


def docker(*args, stdin=None):
    return subprocess.check_output(['docker', *args], input=stdin, text=True, stderr=subprocess.PIPE).strip()


def sql(container, database, query):
    return docker('exec', '-i', container, 'psql', '-U', 'upcx', '-d', database, '-v', 'ON_ERROR_STOP=1', '-At', stdin=query)


def call(base, path, method='GET', payload=None, token=None, content_type='application/json'):
    headers = {'X-UPCX-Client': 'mobile', 'Content-Type': content_type}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    if isinstance(payload, dict):
        payload = json.dumps(payload).encode()
    started = time.perf_counter()
    with urllib.request.urlopen(urllib.request.Request(base + path, data=payload, headers=headers, method=method), timeout=180) as r:
        data = r.read()
        return time.perf_counter() - started, len(data), json.loads(data) if 'json' in r.headers.get('Content-Type', '') else None


def wait_ready(base):
    started = time.perf_counter()
    while time.perf_counter() - started < 300:
        try:
            call(base, '/actuator/health/liveness')
            return time.perf_counter() - started
        except (OSError, TimeoutError):
            time.sleep(.25)
    raise RuntimeError('Local benchmark API did not start within 300 s')


def seed(container, database, listings, messages):
    seller, buyer, image, listing, conversation = [str(uuid.uuid4()) for _ in range(5)]
    email = f'perf-{buyer}@upc.edu.pe'
    password = 'Synthetic-perf-2026!'
    sql(container, database, f"""
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO students(id,email,name,password_hash,verified) VALUES
 ('{seller}','perf-{seller}@upc.edu.pe','Synthetic seller',crypt('{password}',gen_salt('bf',10)),true),
 ('{buyer}','{email}','Synthetic buyer',crypt('{password}',gen_salt('bf',10)),true);
INSERT INTO images(id,owner_id,content_type,object_key,purpose) VALUES ('{image}','{seller}','image/png','{image}','listing');
INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id)
 SELECT gen_random_uuid(),'{seller}','Synthetic benchmark ' || n,'Synthetic data only',10,'Monterrico','Otros','Usado','{image}' FROM generate_series(1,{listings}) n;
INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id)
 VALUES ('{listing}','{seller}','Synthetic chat listing','Synthetic data only',10,'Monterrico','Otros','Usado','{image}');
INSERT INTO conversations(id,listing_id,buyer_id) VALUES ('{conversation}','{listing}','{buyer}');
INSERT INTO messages(id,conversation_id,sender_id,content) SELECT gen_random_uuid(),'{conversation}','{seller}','Synthetic message ' || n FROM generate_series(1,{messages}) n;
ANALYZE;
""")
    explain = {}
    queries = {
        'catalog': "SELECT id FROM listings WHERE status IN ('available','reserved') ORDER BY created_at DESC,id DESC LIMIT 100",
        'inbox_or': f"SELECT c.id FROM conversations c JOIN listings l ON l.id=c.listing_id WHERE c.buyer_id='{buyer}' OR l.seller_id='{buyer}'",
        'inbox_union': f"SELECT id FROM conversations WHERE buyer_id='{buyer}' UNION SELECT c.id FROM conversations c JOIN listings l ON l.id=c.listing_id WHERE l.seller_id='{buyer}'",
        'messages': f"SELECT id,content FROM messages WHERE conversation_id='{conversation}' ORDER BY created_at DESC,id DESC LIMIT 200",
    }
    for name, query in queries.items():
        explain[name] = json.loads(sql(container, database, 'EXPLAIN (ANALYZE,BUFFERS,FORMAT JSON) ' + query))
    return email, password, explain


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', default='http://127.0.0.1:8080')
    parser.add_argument('--image', help='Local Docker image to benchmark under the free-tier CPU and memory quota')
    parser.add_argument('--database-container', default='upcx-db-1')
    parser.add_argument('--port', type=int, default=8081)
    parser.add_argument('--java-options', default='-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError')
    parser.add_argument('--listings', type=int, default=5000)
    parser.add_argument('--messages', type=int, default=20000)
    parser.add_argument('--samples', type=int, default=5)
    parser.add_argument('--photo', type=Path, help='Synthetic JPEG/PNG; defaults to tiny PNG, not a camera benchmark')
    parser.add_argument('--allow-remote', action='store_true')
    parser.add_argument('--output', type=Path, default=Path('target/perf.json'))
    args = parser.parse_args()
    if not (1 <= args.samples <= 100 and 1 <= args.listings <= 100000 and 1 <= args.messages <= 1000000):
        parser.error('Use positive bounded sample/data counts')
    host = urllib.parse.urlparse(args.url).hostname
    if not args.image and host not in ('localhost', '127.0.0.1', '::1') and not args.allow_remote:
        parser.error('Remote requests require --allow-remote and a synthetic account')
    database = 'upcx_perf_' + uuid.uuid4().hex
    container = 'upcx-perf-' + uuid.uuid4().hex[:12]
    report = {'completed': False, 'measured_at_utc': datetime.now(timezone.utc).isoformat(), 'image': args.image, 'java_options': args.java_options, 'samples': args.samples,
              'synthetic_photo': str(args.photo.name) if args.photo else '1px PNG (not representative of camera photos)'}
    created = False
    running = False
    try:
        if args.image:
            sql(args.database_container, 'postgres', f'CREATE DATABASE {database};')
            created = True
            base = f'http://127.0.0.1:{args.port}'
            started = time.perf_counter()
            networks = json.loads(docker('inspect', '--format', '{{json .NetworkSettings.Networks}}', args.database_container))
            network = next(iter(networks))
            docker('run', '-d', '--name', container, '--cpus=0.1', '--memory=512m',
                   '--network', network, '-p', f'127.0.0.1:{args.port}:8080',
                   '-e', 'PORT=8080', '-e', f'DB_URL=jdbc:postgresql://{args.database_container}:5432/{database}',
                   '-e', 'COOKIE_SECURE=false', '-e', 'JAVA_TOOL_OPTIONS=' + args.java_options, args.image)
            running = True
            report['image_id'] = docker('inspect', '--format', '{{.Image}}', container)
            wait_ready(base)
            report['startup_liveness_s'] = time.perf_counter() - started
            print('startup_liveness_s:', report['startup_liveness_s'], flush=True)
            email, password, report['explain'] = seed(args.database_container, database, args.listings, args.messages)
            report['synthetic_rows'] = {'listings': args.listings + 1, 'messages': args.messages}
        else:
            base = args.url.rstrip('/')
            email, password = os.environ['PERF_EMAIL'], os.environ['PERF_PASSWORD']
        elapsed, _, session = call(base, '/api/auth/login', 'POST', {'email': email, 'password': password})
        report['first_login_s'] = elapsed
        token = session['token']
        for name, path, body in [('login', '/api/auth/login', {'email': email, 'password': password}),
                                 ('me', '/api/auth/me', None), ('catalog', '/api/listings?limit=100', None)]:
            measurements = [call(base, path, 'POST' if body else 'GET', body, token)[:2] for _ in range(args.samples)]
            report[name] = {'median_s': statistics.median(t for t, _ in measurements),
                            'max_s': max(t for t, _ in measurements), 'bytes': measurements[-1][1]}
        photo = args.photo.read_bytes() if args.photo else PNG
        boundary = 'upcx-perf-' + uuid.uuid4().hex
        payload = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="synthetic.jpg"\r\n'
                   'Content-Type: application/octet-stream\r\n\r\n').encode() + photo + f'\r\n--{boundary}--\r\n'.encode()
        elapsed, _, uploaded = call(base, '/api/images', 'POST', payload, token, f'multipart/form-data; boundary={boundary}')
        report['upload'] = {'seconds': elapsed, 'input_bytes': len(photo)}
        report['completed'] = True
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
        print(json.dumps({k: v for k, v in report.items() if k != 'explain'}, indent=2))
        print(f'Full report with query plans: {args.output}')
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
        if running:
            docker('rm', '-f', container)
        if created:
            sql(args.database_container, 'postgres', f'DROP DATABASE {database} WITH (FORCE);')


if __name__ == '__main__':
    main()
