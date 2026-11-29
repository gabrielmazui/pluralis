import { randomBytes } from 'node:crypto';
import { existsSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';

const envPath = '.env';
const legacyPath = process.argv[2] ?? 'secrets/data-encryption.key';
const env = existsSync(envPath) ? readFileSync(envPath, 'utf8') : '';
const assignments = [...env.matchAll(/^[ \t]*(?:export[ \t]+)?DATA_ENCRYPTION_KEY[ \t]*=([^\r\n]*)/gm)];

if (assignments.length > 1) {
  throw new Error('Há mais de uma definição de DATA_ENCRYPTION_KEY no .env.');
}
if (assignments[0]?.[1].trim()) {
  console.log('DATA_ENCRYPTION_KEY já está configurada no .env e foi preservada.');
  process.exit(0);
}
if (process.argv[2] && !existsSync(legacyPath)) {
  throw new Error('O arquivo da chave anterior não existe.');
}

const reused = existsSync(legacyPath);
const key = reused ? readFileSync(legacyPath, 'utf8').trim() : randomBytes(32).toString('base64');
if (!/^[A-Za-z0-9+/]{43}=$/.test(key) || Buffer.from(key, 'base64').length !== 32) {
  throw new Error('A chave anterior é inválida. O .env não foi alterado.');
}

const entry = `DATA_ENCRYPTION_KEY=${key}`;
const newline = env.includes('\r\n') ? '\r\n' : '\n';
const updated = assignments.length
  ? env.replace(assignments[0][0], entry)
  : env + (env && !env.endsWith('\n') ? newline : '') + entry + newline;
const temp = `.env.${randomBytes(12).toString('hex')}.tmp`;
writeFileSync(temp, updated, { flag: 'wx', mode: 0o600 });
try {
  renameSync(temp, envPath);
} finally {
  rmSync(temp, { force: true });
}
console.log(reused ? 'A chave existente foi copiada para o .env.' : 'Chave criada no .env.');
