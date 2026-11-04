import unittest
from unittest.mock import Mock
from migrate_public_media import connection_url, copy_and_check, head_or_missing, migrate_photo, CACHE


class S3Error(Exception):
    def __init__(self, code):
        self.response = {"Error": {"Code": code}}


class SyntheticStore:
    def __init__(self, objects):
        self.objects = objects.copy()
        self.copies = []

    def head_object(self, Bucket, Key):
        try:
            return self.objects[Bucket, Key].copy()
        except KeyError:
            raise S3Error('404') from None

    def copy_object(self, **request):
        source = request['CopySource']
        metadata = self.head_object(Bucket=source['Bucket'], Key=source['Key'])
        if request['CopySourceIfMatch'] != metadata['ETag']:
            raise S3Error('PreconditionFailed')
        metadata.update(ContentType=request['ContentType'], CacheControl=request['CacheControl'])
        self.objects[request['Bucket'], request['Key']] = metadata
        self.copies.append(request)


def metadata(size=50, mime='image/jpeg', tag='"full"', cache=None):
    return dict(ContentLength=size, ContentType=mime, ETag=tag, CacheControl=cache)


class PublicMediaMigrationTests(unittest.TestCase):
    def test_jdbc_options_are_translated_without_disabling_tls(self):
        self.assertEqual('postgresql://host/db?sslmode=verify-full&channel_binding=require',
                         connection_url('jdbc:postgresql://host/db?sslmode=verify-full&sslfactory=driver.Factory&channelBinding=require'))

    def test_copy_checks_size_type_cache_and_entity_tag(self):
        store = Mock()
        store.head_object.side_effect = [dict(ETag='"hash"', ContentLength=50),
                                          dict(ETag='"hash"', ContentLength=50, ContentType='image/png', CacheControl=CACHE)]
        copy_and_check(store, 'private', 'public', 'legacy.png', 'listing/id/full', 'image/png')
        self.assertEqual({'Bucket': 'private', 'Key': 'legacy.png'}, store.copy_object.call_args.kwargs['CopySource'])
        self.assertEqual('"hash"', store.copy_object.call_args.kwargs['CopySourceIfMatch'])
        self.assertEqual('public', store.copy_object.call_args.kwargs['Bucket'])

    def test_incomplete_copy_is_never_accepted(self):
        store = Mock()
        store.head_object.side_effect = [dict(ETag='"hash"', ContentLength=50),
                                          dict(ETag='"hash"', ContentLength=0, ContentType='image/png', CacheControl=CACHE)]
        with self.assertRaises(RuntimeError):
            copy_and_check(store, 'private', 'public', 'legacy.png', 'listing/id/full', 'image/png')

    def test_new_format_keys_in_private_bucket_are_copied_with_their_own_thumbnail(self):
        store = SyntheticStore({('private', 'listing/id/full'): metadata(),
                                ('private', 'listing/id/thumb'): metadata(17, 'image/png', '"thumb"')})
        key, mime, copies = migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')
        self.assertEqual(('listing/id/full', 'image/jpeg', 2), (key, mime, copies))
        self.assertEqual('listing/id/thumb', store.copies[1]['CopySource']['Key'])
        self.assertEqual(metadata(17, 'image/png', '"thumb"', CACHE), store.objects['public', 'listing/id/thumb'])
        self.assertIn(('private', 'listing/id/thumb'), store.objects)

    def test_verified_public_objects_make_retries_idempotent(self):
        store = SyntheticStore({('private', 'listing/id/full'): metadata(),
                                ('private', 'listing/id/thumb'): metadata(17, 'image/jpeg', '"thumb"')})
        migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')
        self.assertEqual(0, migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')[2])
        self.assertEqual(2, len(store.copies))

    def test_legacy_key_is_the_source_of_both_variants(self):
        store = SyntheticStore({('private', 'legacy.png'): metadata(80, 'image/png')})
        self.assertEqual(('listing/id/full', 'image/png', 2),
                         migrate_photo(store, 'private', 'public', 'id', 'legacy.png', 'image/png'))
        self.assertEqual(['legacy.png', 'legacy.png'], [request['CopySource']['Key'] for request in store.copies])

    def test_partial_migration_copies_only_the_missing_variant(self):
        store = SyntheticStore({('private', 'listing/id/full'): metadata(),
                                ('private', 'listing/id/thumb'): metadata(17, 'image/jpeg', '"thumb"'),
                                ('public', 'listing/id/full'): metadata(cache=CACHE)})
        self.assertEqual(1, migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')[2])
        self.assertEqual('listing/id/thumb', store.copies[0]['Key'])

    def test_valid_public_objects_survive_removed_originals(self):
        store = SyntheticStore({('public', 'listing/id/full'): metadata(cache=CACHE),
                                ('public', 'listing/id/thumb'): metadata(17, 'image/png', '"thumb"', CACHE)})
        self.assertEqual(0, migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')[2])
        self.assertEqual([], store.copies)

    def test_bad_existing_target_is_replaced_from_the_private_original(self):
        store = SyntheticStore({('private', 'listing/id/full'): metadata(),
                                ('private', 'listing/id/thumb'): metadata(17, 'image/jpeg', '"thumb"'),
                                ('public', 'listing/id/full'): metadata(size=0, cache=CACHE)})
        self.assertEqual(2, migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')[2])
        self.assertEqual(metadata(cache=CACHE), store.objects['public', 'listing/id/full'])

    def test_missing_source_and_bad_target_fail_instead_of_publishing_a_row(self):
        for target in (None, metadata(size=0, cache=CACHE), metadata(cache=None)):
            with self.subTest(target=target):
                store = SyntheticStore({('public', 'listing/id/full'): target} if target else {})
                with self.assertRaises(RuntimeError):
                    migrate_photo(store, 'private', 'public', 'id', 'listing/id/full', 'image/jpeg')
                self.assertEqual([], store.copies)

    def test_permission_errors_are_not_treated_as_missing_objects(self):
        store = Mock()
        store.head_object.side_effect = S3Error('AccessDenied')
        with self.assertRaises(S3Error):
            head_or_missing(store, 'private', 'listing/id/full')


if __name__ == '__main__':
    unittest.main()
