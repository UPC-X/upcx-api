#!/usr/bin/env python3
"""Exercise product management, private evidence and compatibility on a disposable local/CI API."""
import datetime
import http.cookiejar
import json
import pathlib
import urllib.request
import uuid
from smoke import API, PNG, Client, account, mail_code

# The served contract must be the one in the repository, whatever its version.
CONTRACT_VERSION = json.loads((pathlib.Path(__file__).resolve().parents[1] / 'docs' / 'openapi.json')
                              .read_text(encoding='utf-8'))['info']['version']


def code_login_check():
    """v0.3 access by emailed code, profile edit, catalog vocabulary and listing filters."""
    c = Client()
    email = 'synthetic-code-' + uuid.uuid4().hex + '@upc.edu.pe'
    challenge = c.call('/auth/code', {'email': email})['challengeId']
    c.token = c.call('/auth/code/verify', {'challengeId': challenge, 'code': mail_code(email)})['token']
    profile = c.call('/me/profile', {'name': 'Estudiante de prueba', 'campus': 'Villa', 'career': 'Ingeniería',
                                     'cycle': '7', 'language': 'es', 'paymentPhone': None}, method='PUT')
    assert profile['email'] == email and profile['campus'] == 'Villa' and profile['payment_phone'] is None
    assert 'Como nuevo' in c.call('/meta')['conditions']
    assert isinstance(c.call('/listings?condition=Usado&type=product&sort=price_asc&min_price=0&max_price=100'), list)
    c.call('/me/profile', {'name': 'Estudiante de prueba', 'campus': 'Atlántida', 'language': 'es'}, method='PUT', status=400)


def photos_status_history_check():
    """v0.3-b: several photos, paused listings, read markers, history and the rating breakdown."""
    seller, buyer = account('web'), account()
    photos = [seller.upload() for _ in range(3)]
    payload = {'title': 'Fotos MVP '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética',
               'price': 20, 'campus': 'Villa', 'category': 'Otros', 'condition': 'Usado', 'imageIds': photos[::-1]}
    listing = seller.call('/listings', payload)
    lid = listing['id']
    assert listing['image_id'] == photos[2] and listing['image_ids'] == photos[::-1]
    seller.call('/listings', {**payload, 'imageIds': []}, status=400)
    seller.call('/listings/'+lid+'/status', {'status': 'paused'}, method='PUT')
    assert buyer.call('/listings/'+lid)['status'] == 'paused'
    buyer.call('/listings/'+lid+'/contact', {}, status=409)
    seller.call('/listings/'+lid+'/status', {'status': 'reserved'}, method='PUT', status=400)
    seller.call('/listings/'+lid+'/status', {'status': 'available'}, method='PUT')
    cid = buyer.call('/listings/'+lid+'/contact', {})['id']
    buyer.call('/conversations/'+cid+'/messages', {'content': 'Hola, ¿sigue disponible?'})
    inbox = next(c for c in seller.call('/conversations') if c['id'] == cid)
    assert inbox['unread_count'] == 1 and inbox['last_message'] == 'Hola, ¿sigue disponible?'
    seller.call('/conversations/'+cid+'/read', {})
    assert next(c for c in seller.call('/conversations') if c['id'] == cid)['unread_count'] == 0
    meeting = (datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=1)).isoformat()
    buyer.call('/conversations/'+cid+'/deal', {'price': 20, 'campus': 'Villa', 'meetingPoint': 'Biblioteca', 'meetingAt': meeting})
    seller.call('/conversations/'+cid+'/deal/accept', {})
    buyer.call('/conversations/'+cid+'/deal/confirm', {})
    seller.call('/conversations/'+cid+'/deal/confirm', {})
    buyer.call('/conversations/'+cid+'/reviews', {'rating': 4, 'comment': 'Entrega sintética conforme'})
    sold = seller.call('/me/history?role=selling')
    assert sold[0]['conversation_id'] == cid and sold[0]['reviewed'] is False
    assert buyer.call('/me/history')[0]['reviewed'] is True
    seller.call('/me/history?role=all', status=400)
    assert buyer.call('/students/'+seller.me['id'])['rating_breakdown'] == {'1': 0, '2': 0, '3': 0, '4': 1, '5': 0}


def main():
    assert Client().call('/openapi.json')['info']['version'] == CONTRACT_VERSION
    code_login_check()
    seller, buyer, stranger = account('web'), account(), account()
    image = seller.upload()
    payload = {'title': 'Libro MVP '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética',
               'price': 35, 'campus': 'San Miguel', 'category': 'Libros',
               'condition': 'Usado', 'imageId': image}
    listing = seller.call('/listings', payload)
    lid = listing['id']
    assert buyer.call('/listings/'+lid)['seller_id'] == seller.me['id']
    assert any(l['id'] == lid for l in seller.call('/me/listings'))
    assert not any(l['id'] == lid for l in buyer.call('/me/listings'))
    buyer.call('/listings/'+lid, payload, method='PUT', status=403)
    buyer.call('/listings/'+lid, method='DELETE', status=403)
    changed = {**payload, 'description': 'Descripción actualizada', 'price': 40}
    assert seller.call('/listings/'+lid, changed, method='PUT')['price'] == 40
    seller.call('/listings/'+lid, {**changed, 'price': -1}, method='PUT', status=400)
    buyer.call('/me/favorites/'+lid, method='PUT')
    buyer.call('/me/favorites/'+lid, method='PUT')
    favorites = buyer.call('/me/favorites')
    assert len([l for l in favorites if l['id'] == lid]) == 1
    assert seller.call('/me/favorites') == []
    buyer.call('/me/favorites/'+lid, method='DELETE')
    buyer.call('/me/favorites/'+lid, method='DELETE')
    assert buyer.call('/me/favorites') == []
    buyer.call('/listings?limit=0', status=400)
    buyer.call('/me/listings?offset=-1', status=400)
    buyer.call('/conversations?limit=101', status=400)
    buyer.call('/students/'+seller.me['id']+'?limit=0', status=400)
    assert len(buyer.call('/listings?limit=1')) <= 1
    assert isinstance(buyer.call('/listings?offset=999999'), list)
    seller.multipart(content=b'broken png', status=400)

    # Withdrawal preserves the resource and stays private to its owner.
    withdrawn = seller.call('/listings', {**payload, 'title': 'Retirada de prueba'})
    wid = withdrawn['id']
    buyer.call('/me/favorites/'+wid, method='PUT')
    assert seller.call('/listings/'+wid, method='DELETE')['status'] == 'withdrawn'
    assert seller.call('/listings/'+wid, method='DELETE')['status'] == 'withdrawn'
    assert seller.call('/listings/'+wid)['id'] == wid
    buyer.call('/listings/'+wid, status=404)
    assert not any(l['id'] == wid for l in buyer.call('/listings'))
    assert not any(l['id'] == wid for l in buyer.call('/me/favorites'))
    buyer.call('/listings/'+wid+'/contact', {}, status=409)

    cid = buyer.call('/listings/'+lid+'/contact', {})['id']
    path = '/conversations/'+cid
    buyer.multipart(path+'/payment-evidences', status=409)
    proposal = {'price': 38, 'campus': 'San Miguel', 'meetingPoint': 'Biblioteca',
                'meetingAt': (datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=1)).isoformat()}
    buyer.call(path+'/deal', proposal)
    seller.call('/listings/'+lid, payload, method='PUT', status=409)
    seller.call('/listings/'+lid, method='DELETE', status=409)
    seller.call(path+'/deal/accept', {})
    stranger.multipart(path+'/payment-evidences', status=403)
    stranger.call(path+'/payment-evidences', status=403)
    evidence = buyer.multipart(path+'/payment-evidences')
    evid = evidence['id']
    evid_image = evidence['image_id']
    assert buyer.call(path+'/payment-evidences')[0]['id'] == evid
    assert seller.call(path+'/payment-evidences')[0]['author_id'] == buyer.me['id']
    # A private evidence image cannot be published or fetched through public /images.
    buyer.call('/listings', {**payload, 'imageId': evid_image}, status=403)
    Client().call('/images/'+evid_image, status=404)
    Client().call('/payment-evidences/'+evid+'/image', status=401)
    stranger.call('/payment-evidences/'+evid+'/image', status=403)
    for participant in (buyer, seller):
        headers = {'X-UPCX-Client': participant.kind}
        if participant.token:
            headers['Authorization'] = 'Bearer '+participant.token
        req = urllib.request.Request(API+'/api/payment-evidences/'+evid+'/image', headers=headers)
        with participant.opener.open(req) as result:
            assert result.headers['Content-Type'].startswith('image/png')
            assert result.headers['Cache-Control'] == 'no-store'
            assert result.read().startswith(b'\x89PNG\r\n\x1a\n')
    buyer.call(path+'/deal/confirm', {})
    assert seller.call(path)['deal']['status'] == 'agreed'
    seller.call(path+'/deal/confirm', {})
    buyer.multipart(path+'/payment-evidences', status=409)
    buyer.call(path+'/reviews', {'rating': 5, 'comment': 'Entrega sintética conforme'})
    profile = buyer.call('/students/'+seller.me['id'])
    assert profile['rating'] == 5 and profile['review_count'] == 1
    assert profile['reviews'][0]['rating'] == 5
    assert 'email' not in json.dumps(profile)
    assert seller.call(path+'/payment-evidences')[0]['id'] == evid

    # Inbox sorting follows message activity rather than listing creation.
    newer = seller.call('/listings', {**payload, 'title': 'Segundo hilo'})
    cid2 = buyer.call('/listings/'+newer['id']+'/contact', {})['id']
    buyer.call('/conversations/'+cid2+'/messages', {'content': 'Primer mensaje'})
    buyer.call(path+'/messages', {'content': 'Última actividad en el primer hilo'})
    assert seller.call('/conversations')[0]['id'] == cid
    assert isinstance(seller.call(path)['messages'], list)
    buyer.call('/students/'+str(uuid.uuid4()), status=404)
    photos_status_history_check()
    print('PASS: product detail/ownership/edit/withdraw, pagination, idempotent favorites, private evidence, reputation, inbox activity, photos, pause, read markers and history.')


if __name__ == '__main__':
    main()
