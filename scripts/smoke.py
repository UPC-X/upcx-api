#!/usr/bin/env python3
"""Integration checks against a disposable local/CI API and Mailpit. Uses synthetic accounts."""
import base64, concurrent.futures, datetime, http.cookiejar, json, os, re, time, urllib.request, urllib.error, uuid
API=os.getenv('API_URL','http://localhost:8080')
MAIL=os.getenv('MAILPIT_URL','http://localhost:8025')
PASSWORD='Synthetic-test-password-2026!'
PNG=base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j6xkAAAAASUVORK5CYII=')
class Client:
 def __init__(self,kind='mobile'):
  self.kind=kind;self.token=None;self.opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
 def call(self,path,body=None,status=200,method=None,headers=None):
  h={'X-UPCX-Client':self.kind}
  if self.token:h['Authorization']='Bearer '+self.token
  if body is not None:h['Content-Type']='application/json'
  if headers:h.update(headers)
  data=json.dumps(body).encode() if body is not None else None
  req=urllib.request.Request(API+'/api'+path,data=data,headers=h,method=method or ('POST' if body is not None else 'GET'))
  wait=None
  try:
   r=self.opener.open(req);code=r.status;data=r.read()
  except urllib.error.HTTPError as e:code=e.code;data=e.read();wait=e.headers.get('Retry-After')
  # The account budget is per address and minute: a long run waits it out, as any client would.
  if code==429 and status!=429 and b'auth.too_many_attempts' in data:
   time.sleep(int(wait or 60));return self.call(path,body,status,method,headers)
  assert code==status,(path,code,status,data[:300])
  try:
   result=json.loads(data) if data else None
   if os.getenv('UPCX_VALIDATE_CONTRACT') and code<400:
    from check_contract import validate_response
    validate_response(path,req.method,code,result)
   return result
  except json.JSONDecodeError:return data.decode()
 def multipart(self,path='/images',content=PNG,status=200,fields=None):
  boundary='upcx'+uuid.uuid4().hex
  data=b''.join(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode() for k,v in (fields or {}).items())
  data+=(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="test.png"\r\nContent-Type: image/png\r\n\r\n').encode()+content+f'\r\n--{boundary}--\r\n'.encode()
  h={'X-UPCX-Client':self.kind,'Content-Type':'multipart/form-data; boundary='+boundary}
  if self.token:h['Authorization']='Bearer '+self.token
  try:
   r=self.opener.open(urllib.request.Request(API+'/api'+path,data=data,headers=h));code=r.status;data=r.read()
  except urllib.error.HTTPError as e:code=e.code;data=e.read()
  assert code==status,(path,code,status,data[:300])
  result=json.loads(data) if data else None
  if os.getenv('UPCX_VALIDATE_CONTRACT') and code<400:
   from check_contract import validate_response
   validate_response(path,'POST',code,result)
  return result
 def upload(self):return self.multipart()['id']
def mail_code(email):
 for _ in range(30):
  messages=json.load(urllib.request.urlopen(MAIL+'/api/v1/messages'))['messages']
  for m in messages:
   if any(t['Address']==email for t in m['To']):
    detail=json.load(urllib.request.urlopen(MAIL+'/api/v1/message/'+m['ID']))
    return re.search(r'\b(\d{6})\b',detail['Text']).group(1)
  time.sleep(.2)
 raise AssertionError('Mailpit did not receive code')
def account(kind='mobile'):
 c=Client(kind);email='synthetic-'+uuid.uuid4().hex+'@upc.edu.pe'
 challenge=c.call('/auth/register',{'email':email,'name':'Estudiante de prueba','password':PASSWORD})['challengeId']
 c.call('/auth/login',{'email':email,'password':PASSWORD},status=401)
 code=mail_code(email)
 wrong='000000' if code!='000000' else '111111'
 c.call('/auth/verify',{'challengeId':challenge,'code':wrong},status=400)
 c.call('/auth/verify',{'challengeId':challenge,'code':code})
 c.call('/auth/verify',{'challengeId':challenge,'code':code},status=400)
 result=c.call('/auth/login',{'email':email,'password':PASSWORD});c.token=result.get('token')
 if kind=='web':assert 'token' not in result
 c.me=c.call('/auth/me');c.email=email
 c.call('/me/terms',{'version':c.me['terms_version']})
 return c

def main():
 anonymous=Client();anonymous.call('/listings',status=401)
 anonymous.call('/auth/register',{'email':'invalid@example.test','name':'Test','password':PASSWORD},status=400)
 seller=account('web');buyer=account();other=account()
 image=seller.upload()
 payload={'title':'Calculadora de prueba','description':'Datos sintéticos para integración','price':65,'campus':'Monterrico','category':'Tecnología','condition':'Usado','imageId':image}
 buyer.call('/listings',payload,status=403)
 listing=seller.call('/listings',payload)
 seller.call('/listings/'+listing['id']+'/contact',{},status=400)
 conversation=buyer.call('/listings/'+listing['id']+'/contact',{})['id']
 assert buyer.call('/listings/'+listing['id']+'/contact',{})['id']==conversation
 path='/conversations/'+conversation
 other.call(path,status=403);other.call(path+'/messages',{'content':'Forbidden'},status=403)
 buyer.call(path+'/messages',{'content':'¿Nos encontramos en campus?'})
 assert seller.call(path)['messages'][0]['content']=='¿Nos encontramos en campus?'
 proposal={'price':60,'campus':'Monterrico','meetingPoint':'Biblioteca','meetingAt':(datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=1)).isoformat()}
 buyer.call(path+'/deal',{**proposal,'campus':'Villa'},status=400)
 buyer.call(path+'/deal',proposal)
 buyer.call(path+'/deal/confirm',{},status=409)
 buyer.call(path+'/reviews',{'rating':5,'comment':'Prematura'},status=409)
 other.call(path+'/deal/accept',{},status=403)
 seller.call(path+'/deal/accept',{})
 other.call('/listings/'+listing['id']+'/contact',{},status=409)
 # Web revises the meeting, mobile reads the same terms and must accept again.
 revised=seller.call(path+'/deal',{**proposal,'meetingPoint':'Patio principal','price':58},method='PUT')['deal']
 assert revised['status']=='proposed' and revised['proposer_id']==buyer.me['id']
 assert revised['seller_accepted'] and not revised['buyer_accepted']
 assert buyer.call('/listings/'+listing['id'])['status']=='available'
 assert buyer.call(path)['deal']['meeting_point']=='Patio principal'
 seller.call(path+'/deal/confirm',{},status=409)
 seller.call(path+'/deal/accept',{})
 assert buyer.call(path)['deal']['status']=='proposed'
 buyer.call(path+'/deal/accept',{})
 buyer.call(path+'/deal/confirm',{})
 seller.call(path+'/deal',proposal,status=409,method='PUT')
 buyer.call(path+'/reviews',{'rating':5,'comment':'Todavía prematura'},status=409)
 d=seller.call(path+'/deal/confirm',{})
 assert d['deal']['status']=='completed'
 buyer.call(path+'/reviews',{'rating':5,'comment':'Entrega conforme'})
 buyer.call(path+'/reviews',{'rating':5,'comment':'Duplicada'},status=409)
 seller.call(path+'/deal/cancel',{},status=409)
 assert not any(l['id']==listing['id'] for l in buyer.call('/listings'))
 assert buyer.call('/listings/'+listing['id'])['status']=='sold'
 # Two accepted deals racing for the same listing must yield exactly one reservation.
 listing2=seller.call('/listings',payload)
 a=buyer.call('/listings/'+listing2['id']+'/contact',{})['id'];b=other.call('/listings/'+listing2['id']+'/contact',{})['id']
 buyer.call('/conversations/'+a+'/deal',proposal);other.call('/conversations/'+b+'/deal',proposal)
 def accept(id):
  c=Client(); result=c.call('/auth/login',{'email':seller.email,'password':PASSWORD});c.token=result['token']
  try:return (id,c.call('/conversations/'+id+'/deal/accept',{})['deal']['status'])
  except AssertionError as e:
   assert e.args[0][1]==409,e
   return (id,'conflict')
 with concurrent.futures.ThreadPoolExecutor(2) as pool:results=list(pool.map(accept,[a,b]))
 assert sorted(r[1] for r in results)==['agreed','conflict'],results
 winner=next(r[0] for r in results if r[1]=='agreed');loser=next(r[0] for r in results if r[1]=='conflict')
 seller.call('/conversations/'+winner+'/deal/cancel',{})
 seller.call('/conversations/'+loser+'/deal/accept',{})
 # Cross-site mutation and missing custom header are blocked.
 seller.call('/auth/logout',{},status=403,headers={'X-UPCX-Client':''})
 seller.call('/auth/logout',{},status=403,headers={'Origin':'https://untrusted.example'})
 # Exhaust the OTP attempt budget, even when the next code is correct.
 locked=Client();email='synthetic-'+uuid.uuid4().hex+'@upc.edu.pe'
 cid=locked.call('/auth/register',{'email':email,'name':'Límite','password':PASSWORD})['challengeId'];code=mail_code(email)
 wrong='000000' if code!='000000' else '111111'
 for _ in range(5):locked.call('/auth/verify',{'challengeId':cid,'code':wrong},status=400)
 locked.call('/auth/verify',{'challengeId':cid,'code':code},status=400)
 # Recovery revokes the previous mobile session.
 # Cooldown is intentional; use the account created earliest and wait only if necessary.
 for _ in range(65):
  try:reset=buyer.call('/auth/forgot',{'email':buyer.email});break
  except AssertionError as e:
   assert e.args[0][1]==429,e;time.sleep(1)
 buyer.call('/auth/reset',{'challengeId':reset['challengeId'],'code':mail_code(buyer.email),'password':PASSWORD+'new'})
 buyer.call('/auth/me',status=401)
 seller.call('/auth/logout',{});seller.call('/auth/me',status=401)
 print('PASS: institutional verification, OTP budget/reuse, cookie + bearer sessions, ownership, image upload, chat, revised meeting consent, bilateral completion, sold catalog removal, reviews, concurrent reservations, cancellation, CSRF, recovery and logout.')
 if os.getenv('UPCX_TEST_HANDOFF'):
  path=os.environ['UPCX_TEST_HANDOFF'];fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_TRUNC,0o600)
  with os.fdopen(fd,'w') as f:json.dump({'sellerEmail':seller.email,'buyerEmail':buyer.email,'sellerPassword':PASSWORD,'buyerPassword':PASSWORD+'new'},f)
if __name__=='__main__':main()
