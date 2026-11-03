#!/usr/bin/env python3
"""Copy only existing listing photos to full/thumb in a separate public bucket.

Install: python -m pip install -r scripts/requirements-media.txt
Dry-run is the default. Apply only in an API maintenance window, after DNS/buckets,
CDN purge credentials and a database backup have been checked. Originals are retained
for rollback. No images are decoded, no payment evidence rows are selected.

R2 CopyObject: https://developers.cloudflare.com/r2/api/s3/api/
"""
import argparse
import os
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

CACHE = "public, max-age=31536000, immutable"


def connection_url(value):
    if value.startswith("jdbc:"):
        value = value[5:]
    parts = urlsplit(value)
    options = {key: val for key, val in parse_qsl(parts.query) if key != "sslfactory"}
    if "channelBinding" in options:
        options["channel_binding"] = options.pop("channelBinding")
    return urlunsplit((parts.scheme, parts.netloc, parts.path, urlencode(options), parts.fragment))


def head_or_missing(client, bucket, key):
    try:
        return client.head_object(Bucket=bucket, Key=key)
    except Exception as error:
        response = getattr(error, "response", {})
        code = response.get("Error", {}).get("Code", "")
        if code in ("404", "NoSuchKey", "NotFound") or response.get("ResponseMetadata", {}).get("HTTPStatusCode") == 404:
            return None
        raise  # An authorization or network failure must never be mistaken for an absent object.


def verified_target(target, content_type, original=None):
    if (not target or target.get("ContentLength", 0) <= 0 or not target.get("ETag")
            or target.get("ContentType") != content_type or target.get("CacheControl") != CACHE):
        return False
    return original is None or (target["ContentLength"] == original["ContentLength"]
                                and target["ETag"] == original["ETag"])


def copy_and_check(client, source_bucket, target_bucket, source_key, target_key, content_type, original=None):
    original = original or client.head_object(Bucket=source_bucket, Key=source_key)
    client.copy_object(Bucket=target_bucket, Key=target_key,
                       CopySource={"Bucket": source_bucket, "Key": source_key},
                       CopySourceIfMatch=original["ETag"], MetadataDirective="REPLACE",
                       ContentType=content_type, CacheControl=CACHE)
    copied = client.head_object(Bucket=target_bucket, Key=target_key)
    if not verified_target(copied, content_type, original):
        raise RuntimeError("Copy verification failed; original database key retained")
    return copied


def ensure_public_variant(client, source_bucket, target_bucket, source_key, target_key, fallback_type):
    original = head_or_missing(client, source_bucket, source_key)
    existing = head_or_missing(client, target_bucket, target_key)
    if original is None:
        # A resumed run can find a completed public object after its private original was removed.
        # Without an original, never overwrite a bad/empty target or silently invent another variant.
        content_type = existing.get("ContentType") if existing else None
        if content_type in ("image/png", "image/jpeg") and verified_target(existing, content_type):
            return existing, False
        raise RuntimeError("No verified public object or private source for a listing variant; database row retained")
    content_type = original.get("ContentType", fallback_type)
    if content_type not in ("image/png", "image/jpeg") or original.get("ContentLength", 0) <= 0 or not original.get("ETag"):
        raise ValueError("Unsupported or incomplete private image metadata; database row retained")
    if verified_target(existing, content_type, original):
        return existing, False
    copied = copy_and_check(client, source_bucket, target_bucket, source_key, target_key, content_type, original)
    return copied, True


def migrate_photo(client, source_bucket, target_bucket, image_id, stored_key, content_type):
    full_key = f"listing/{image_id}/full"
    prepared = {}
    copies = 0
    for variant in ("full", "thumb"):
        destination = f"listing/{image_id}/{variant}"
        # A new-format row may still live entirely in the private bucket. Its thumbnail is independent.
        source_key = destination if stored_key == full_key else stored_key
        prepared[variant], copied = ensure_public_variant(client, source_bucket, target_bucket,
                                                         source_key, destination, content_type)
        copies += int(copied)
    return full_key, prepared["full"]["ContentType"], copies


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--api-stopped", action="store_true", help="Confirm the API is stopped for this maintenance window")
    args = parser.parse_args()
    if args.apply and not args.api_stopped:
        parser.error("--apply requires --api-stopped; concurrent account deletion must not race the copy")
    import psycopg
    source = os.environ["R2_BUCKET"]
    target = os.environ["R2_PUBLIC_BUCKET"]
    if source == target:
        raise ValueError("Public and private buckets must differ")
    connect = {"conninfo": connection_url(os.environ["DB_URL"])}
    if os.environ.get("DB_USER"):
        connect["user"] = os.environ["DB_USER"]
    if os.environ.get("DB_PASSWORD"):
        connect["password"] = os.environ["DB_PASSWORD"]
    with psycopg.connect(**connect) as db:
        rows = db.execute("""
            SELECT i.id,i.object_key,i.content_type FROM images i JOIN students s ON s.id=i.owner_id
            WHERE i.purpose='listing' AND s.deleted_at IS NULL
            ORDER BY i.created_at,i.id
            """).fetchall()
        print(f"Listing photos selected: {len(rows)}; mode: {'apply' if args.apply else 'dry-run'}")
        if not args.apply:
            return
        import boto3
        from botocore.config import Config
        client = boto3.client("s3", endpoint_url=os.environ["R2_ENDPOINT"], region_name="auto",
                              aws_access_key_id=os.environ["R2_ACCESS_KEY_ID"],
                              aws_secret_access_key=os.environ["R2_SECRET_ACCESS_KEY"],
                              config=Config(connect_timeout=5, read_timeout=20, retries={"max_attempts": 2},
                                            s3={"addressing_style": "path"}))
        # Each photo commits separately; every run checks both buckets, including rows with new-format keys.
        db.commit()
        migrated = 0
        copies = 0
        for image_id, old_key, content_type in rows:
            with db.transaction():
                current = db.execute("SELECT object_key,purpose FROM images WHERE id=%s FOR UPDATE", (image_id,)).fetchone()
                if current != (old_key, "listing"):
                    continue
                if content_type not in ("image/png", "image/jpeg"):
                    raise ValueError("Unsupported stored content type; original key retained")
                public_key, actual_type, copied = migrate_photo(client, source, target, image_id, old_key, content_type)
                db.execute("UPDATE images SET object_key=%s,content_type=%s WHERE id=%s AND purpose='listing'",
                           (public_key, actual_type, image_id))
                copies += copied
            migrated += 1
        print(f"Verified listing photos: {migrated}; copied variants: {copies}; originals retained for rollback")


if __name__ == "__main__":
    main()
