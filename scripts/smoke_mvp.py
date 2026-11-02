#!/usr/bin/env python3
"""Exercise product management, private evidence and compatibility on a disposable local/CI API."""
import datetime
import http.cookiejar
import json
import pathlib
import time
import urllib.request
import uuid
from smoke import API, PASSWORD, PNG, Client, account, mail_code

# The served contract must be the one in the repository, whatever its version.
CONTRACT_VERSION = json.loads((pathlib.Path(__file__).resolve().parents[1] / 'docs' / 'openapi.json')
                              .read_text(encoding='utf-8'))['info']['version']


def public_support_check():
    """A visitor can submit a private request without receiving an account or public lookup."""
    visitor = Client('web')
    receipt = visitor.call('/support/guest', {'email': 'synthetic-visitor@example.test',
        'subject': 'Synthetic visitor question', 'body': 'Synthetic reception check'}, status=201)
    assert set(receipt) == {'id', 'status'} and receipt['status'] == 'open'
    visitor.call('/me/support', status=401)
    visitor.call('/support/guest', {'email': 'invalid', 'subject': 'Demo', 'body': 'Question'}, status=400)
    meta = visitor.call('/meta', headers={'Accept-Language': 'en-US'})
    assert meta['suggested_meeting_point_options']['Monterrico'][0] == {'value': 'Entrada principal', 'label': 'Main entrance'}
    print('PASS: public support receipt, private lookup, email validation and localized suggested points.')


def first_access(prefix):
    """The first access of the app: one code proves the mailbox, and from then on the password opens the session."""
    c = Client()
    email = prefix + uuid.uuid4().hex + '@upc.edu.pe'
    challenge = c.call('/auth/register', {'email': email, 'name': 'Estudiante de prueba', 'password': PASSWORD})['challengeId']
    c.call('/auth/verify', {'challengeId': challenge, 'code': mail_code(email)})
    c.token = c.call('/auth/login', {'email': email, 'password': PASSWORD})['token']
    return c, email


def first_access_check():
    """First access of the app, profile edit, catalog vocabulary and listing filters."""
    c, email = first_access('synthetic-first-')
    me = c.call('/auth/me')
    assert me['terms_accepted'] is False and me['terms_version']
    c.call('/me/terms', {'version': me['terms_version']})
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


def transactions_check():
    """v0.4: deal history after a cancellation, steps from a stale screen, answered receipts and continuous offers."""
    seller, buyer, other = account('web'), account(), account()
    meeting = (datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=1)).isoformat()
    terms = {'price': 25, 'campus': 'Monterrico', 'meetingPoint': 'Biblioteca', 'meetingAt': meeting}
    item = {'title': 'Calculadora v0.4 '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética', 'price': 25,
            'campus': 'Monterrico', 'category': 'Tecnología', 'condition': 'Usado', 'imageId': seller.upload()}
    single = seller.call('/listings', item)['id']
    path = '/conversations/'+buyer.call('/listings/'+single+'/contact', {})['id']
    first = buyer.call(path+'/deal', {**terms, 'price': 0})['deal']
    assert first['revision'] == 1 and first['holds_reservation'] is False
    assert [step['type'] for step in first['events']] == ['proposed']
    seller.call(path+'/deal/accept', {'dealId': first['id'], 'revision': 1})
    cancelled = seller.call(path+'/deal/cancel', {'dealId': first['id'], 'reason': 'Me cruzo con un examen'})
    assert cancelled['deal']['status'] == 'cancelled' and cancelled['listing_status'] == 'available'
    assert cancelled['deal']['events'][-1]['reason'] == 'Me cruzo con un examen'
    seller.call(path+'/deal/cancel', {'dealId': first['id']})

    # The thread takes a new proposal; with two deals, every step names the one its screen shows.
    second = buyer.call(path+'/deal', terms)
    deal = second['deal']['id']
    assert [d['status'] for d in second['deal_history']] == ['proposed', 'cancelled']
    assert seller.call(path+'/deal/accept', {}, status=409)['code'] == 'deal.id_required'
    assert seller.call(path+'/deal/accept', {'dealId': first['id']}, status=409)['code'] == 'deal.closed'
    buyer.call(path+'/deal', {**terms, 'meetingPoint': 'Patio', 'dealId': deal}, method='PUT')
    assert seller.call(path+'/deal/accept', {'dealId': deal, 'revision': 1}, status=409)['code'] == 'deal.terms_changed'
    agreed = seller.call(path+'/deal/accept', {'dealId': deal, 'revision': 2})['deal']
    assert agreed['status'] == 'agreed' and agreed['holds_reservation'] is True
    assert buyer.call(path+'/deal/no-show', {'dealId': deal}, status=409)['code'] == 'deal.no_show_too_early'

    # The receiver answers the receipt once; a correction keeps the receipt it corrects.
    receipts = path+'/payment-evidences'
    buyer.multipart(receipts, fields={'dealId': deal, 'amount': '1e2'}, status=400)
    sent = buyer.multipart(receipts, fields={'dealId': deal, 'method': 'yape', 'amount': '25.00', 'reference': '4821'})
    assert sent['status'] == 'sent' and sent['method'] == 'yape' and sent['reference'] == '4821'
    assert buyer.call('/payment-evidences/'+sent['id']+'/received', {}, status=403)['code'] == 'evidence.own'
    other.call('/payment-evidences/'+sent['id']+'/disputed', {}, status=403)
    disputed = seller.call('/payment-evidences/'+sent['id']+'/disputed', {'note': 'No veo el abono'})
    assert disputed['status'] == 'disputed' and disputed['reviewed_by'] == seller.me['id']
    correction = buyer.multipart(receipts, fields={'dealId': deal, 'method': 'yape', 'amount': '25.00', 'replacesId': sent['id']})
    assert correction['replaces_id'] == sent['id']
    assert seller.call('/payment-evidences/'+correction['id']+'/received', {})['status'] == 'received'
    stored = seller.call(receipts)
    assert [r['id'] for r in stored] == [sent['id'], correction['id']] and stored[0]['replaced_by'] == correction['id']
    buyer.call(path+'/deal/confirm', {'dealId': deal})
    done = seller.call(path+'/deal/confirm', {'dealId': deal})
    assert done['deal']['status'] == 'completed' and done['listing_status'] == 'sold'
    assert buyer.call(path+'/deal', terms, status=409)['code'] == 'listing.unavailable'
    assert buyer.call(path+'/reviews', {'rating': 4}, status=409)['code'] == 'deal.id_required'
    assert buyer.call(path+'/reviews', {'rating': 4, 'dealId': deal})['reviews'][0]['comment'] is None

    # A continuous offer serves several buyers and repeat purchases without being reserved or sold.
    offer = {'title': 'Tutoría v0.4 '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética', 'price': 15,
             'campus': 'Monterrico', 'category': 'Otros', 'type': 'tutoring', 'continuous': True, 'imageId': seller.upload()}
    tutoring = seller.call('/listings', offer)['id']
    assert seller.call('/listings/'+tutoring+'/status', {'status': 'sold'}, method='PUT', status=409)['code'] == 'listing.continuous_not_sold'
    mine = '/conversations/'+buyer.call('/listings/'+tutoring+'/contact', {})['id']
    theirs = '/conversations/'+other.call('/listings/'+tutoring+'/contact', {})['id']
    for thread, student in ((mine, buyer), (theirs, other)):
        student.call(thread+'/deal', {**terms, 'price': 15})
        agreed = seller.call(thread+'/deal/accept', {})
        assert agreed['deal']['status'] == 'agreed' and agreed['deal']['holds_reservation'] is False
    assert buyer.multipart(mine+'/payment-evidences', fields={'amount': '15'})['amount'] == 15
    buyer.call(mine+'/deal/confirm', {})
    seller.call(mine+'/deal/confirm', {})
    again = buyer.call(mine+'/deal', {**terms, 'price': 15})
    assert again['continuous'] is True and again['listing_status'] == 'available'
    assert [d['status'] for d in again['deal_history']] == ['proposed', 'completed']
    profile = other.call('/students/'+seller.me['id'])
    assert profile['sales_count'] == 2 and profile['no_show_declarations'] == 0


def safety_check():
    """v0.9: a block closes new contact both ways and keeps the history; a report reaches the team without sanctioning."""
    seller, buyer = account('web'), account()
    item = {'title': 'Bloqueo v0.9 '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética', 'price': 15,
            'campus': 'Monterrico', 'category': 'Otros', 'condition': 'Usado', 'imageId': seller.upload()}
    lid = seller.call('/listings', item)['id']
    cid = buyer.call('/listings/'+lid+'/contact', {})['id']
    path = '/conversations/'+cid
    sent = buyer.call(path+'/messages', {'content': 'Mensaje sintético'})['messages'][-1]['id']
    target = '/students/'+buyer.me['id']
    assert seller.call(target)['blocked_by_me'] is False

    seller.call(target+'/block', {})
    seller.call(target+'/block', {})
    assert seller.call('/students/'+seller.me['id']+'/block', {}, status=400)['code'] == 'block.self'
    for person in (buyer, seller):
        assert person.call(path+'/messages', {'content': 'No debe llegar'}, status=403)['code'] == 'contact.closed'
    assert buyer.call('/listings/'+lid+'/contact', {}, status=403)['code'] == 'contact.closed'
    assert not any(l['id'] == lid for l in buyer.call('/listings?seller_id='+seller.me['id']))
    mine, theirs = seller.call(path), buyer.call(path)
    assert mine['contact_closed'] is True and mine['blocked_by_me'] is True and len(mine['messages']) == 1
    assert theirs['contact_closed'] is True and theirs['blocked_by_me'] is False and len(theirs['messages']) == 1
    assert [row['student_id'] for row in seller.call('/me/blocks')] == [buyer.me['id']]
    assert next(c for c in seller.call('/conversations') if c['id'] == cid)['blocked_by_me'] is True

    report = {'reason': 'harassment', 'detail': 'Reporte sintético', 'conversationId': cid, 'messageId': sent}
    receipt = seller.call(target+'/reports', report)
    assert receipt['status'] == 'open' and receipt['message_id'] == sent and 'reporter_id' not in receipt
    assert seller.call(target+'/reports', report, status=409)['code'] == 'report.person_already_open'
    assert seller.call('/students/'+seller.me['id']+'/reports', {'reason': 'other'}, status=403)['code'] == 'report.self'

    seller.call(target+'/block', method='DELETE')
    seller.call(target+'/block', method='DELETE')
    assert seller.call('/me/blocks') == []
    assert buyer.call(path+'/messages', {'content': 'Otra vez en contacto'})['contact_closed'] is False


def terms_check():
    """v0.9: what binds a student waits for the current terms, and an accepted sign-up counts once the mailbox is proven."""
    current, _ = first_access('synthetic-terms-')
    version = current.call('/auth/me')['terms_version']
    item = {'title': 'Términos v0.9', 'description': 'Solo prueba sintética', 'price': 15, 'campus': 'Monterrico',
            'category': 'Otros', 'condition': 'Usado', 'imageId': current.upload()}
    assert current.call('/listings', item, status=403)['code'] == 'terms.acceptance_required'
    assert current.call('/me/terms', {'version': '2000-01'}, status=409)['code'] == 'terms.version_outdated'
    assert current.call('/auth/me')['terms_accepted'] is False
    current.call('/me/terms', {'version': version})
    current.call('/me/terms', {'version': version})
    assert current.call('/auth/me')['terms_accepted'] is True
    assert current.call('/listings', item)['id']

    signup = Client()
    email = 'synthetic-terms-' + uuid.uuid4().hex + '@upc.edu.pe'
    challenge = signup.call('/auth/register', {'email': email, 'name': 'Estudiante de prueba', 'password': PASSWORD,
                                               'termsVersion': version})['challengeId']
    signup.call('/auth/verify', {'challengeId': challenge, 'code': mail_code(email)})
    signup.token = signup.call('/auth/login', {'email': email, 'password': PASSWORD})['token']
    assert signup.call('/auth/me')['terms_accepted'] is True


def account_deletion_check(leaving):
    """v0.9: closing an account takes an emailed code, waits for open deals and keeps the other person's record whole."""
    buyer = account()
    item = {'title': 'Cierre v0.9 '+uuid.uuid4().hex[:8], 'description': 'Solo prueba sintética', 'price': 15,
            'campus': 'Monterrico', 'category': 'Otros', 'condition': 'Usado', 'imageId': leaving.upload()}
    lid = leaving.call('/listings', item)['id']
    path = '/conversations/'+buyer.call('/listings/'+lid+'/contact', {})['id']
    buyer.call(path+'/messages', {'content': 'Mensaje sintético'})
    meeting = (datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=1)).isoformat()
    buyer.call(path+'/deal', {'price': 15, 'campus': 'Monterrico', 'meetingPoint': 'Biblioteca', 'meetingAt': meeting})
    assert leaving.call('/me/deletion/code', {}, status=409)['code'] == 'account.open_deals'
    buyer.call(path+'/deal/cancel', {})

    # A new account waits out the minute between codes, as anyone would.
    for _ in range(65):
        try:
            challenge = leaving.call('/me/deletion/code', {})['challengeId']
            break
        except AssertionError as error:
            assert error.args[0][1] == 429, error
            time.sleep(1)
    code = mail_code(leaving.email)
    wrong = '000000' if code != '000000' else '111111'
    leaving.call('/me/deletion', {'challengeId': challenge, 'code': wrong}, status=400)
    leaving.call('/auth/me')
    leaving.call('/me/deletion', {'challengeId': challenge, 'code': code})

    leaving.call('/auth/me', status=401)
    leaving.call('/auth/login', {'email': leaving.email, 'password': PASSWORD}, status=401)
    buyer.call('/students/'+leaving.me['id'], status=404)
    buyer.call('/listings/'+lid, status=404)
    detail = buyer.call(path)
    assert detail['seller_name'] == 'Cuenta eliminada' and detail['contact_closed'] is True and detail['blocked_by_me'] is False
    assert len(detail['messages']) == 1
    assert buyer.call(path+'/messages', {'content': 'No debe llegar'}, status=403)['code'] == 'contact.closed'
    assert Client().call('/auth/register', {'email': leaving.email, 'name': 'Otra cuenta sintética', 'password': PASSWORD})['challengeId']


def main():
    assert Client().call('/openapi.json')['info']['version'] == CONTRACT_VERSION
    first_access_check()
    leaving = account('web')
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
    transactions_check()
    public_support_check()
    safety_check()
    terms_check()
    account_deletion_check(leaving)
    print('PASS: product detail/ownership/edit/withdraw, pagination, idempotent favorites, private evidence, reputation, inbox activity, photos, pause, read markers, history, deal history, stale-screen steps, answered receipts, continuous offers, blocks, reports about people, versioned terms and account deletion.')


if __name__ == '__main__':
    main()
