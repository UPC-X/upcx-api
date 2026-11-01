// Only used in the Docker builder with a BuildKit secret, never a secret ARG.
import { readFile, rm } from 'node:fs/promises';
import { spawnSync } from 'node:child_process';

const sha = process.env.UPCX_WEB_SHA;
if (!/^[a-f0-9]{40}$/.test(sha ?? '')) throw new Error('An exact web SHA is required.');
const token = (await readFile('/run/secrets/upcx-web-read-token', 'utf8')).trim();
if (!token) throw new Error('Missing web source credential.');
const env = {
  ...process.env,
  GIT_TERMINAL_PROMPT: '0',
  GIT_CONFIG_COUNT: '1',
  GIT_CONFIG_KEY_0: 'http.https://github.com/.extraheader',
  GIT_CONFIG_VALUE_0: `AUTHORIZATION: basic ${Buffer.from(`x-access-token:${token}`).toString('base64')}`,
};
function git(args) {
  const result = spawnSync('git', args, { env, encoding: 'utf8' });
  if (result.status !== 0) throw new Error('Cannot obtain the pinned web source; check read access and SHA.');
  return result.stdout.trim();
}
git(['init', '.']);
git(['fetch', '--depth=1', 'https://github.com/UPC-X/upcx-web.git', sha]);
git(['checkout', '--detach', 'FETCH_HEAD']);
if (git(['rev-parse', 'HEAD']) !== sha) throw new Error('Web checkout SHA mismatch.');
await rm('.git', { recursive: true, force: true });
console.log('Pinned web source obtained; credential and Git metadata are excluded from the image.');
